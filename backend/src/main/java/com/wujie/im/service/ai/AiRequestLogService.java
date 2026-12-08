package com.wujie.im.service.ai;

import com.wujie.im.exception.BusinessException;
import com.wujie.im.service.growth.AiCreditRequests.Kind;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * AI 请求日志：把每次经过 {@link AiCallBilling} 的模型调用写入 ai_request_log，
 * 同时输出一行只含元数据的运行日志。记录失败只 warn，不影响 AI 调用本身。
 */
@Slf4j
@Service
public class AiRequestLogService {
    /** 三段文本（系统提示词 / 用户输入 / 回复）各自的截断长度。 */
    public static final int MAX_TEXT = 4000;
    /** 保留天数，超期记录由定时任务清理。 */
    public static final int RETENTION_DAYS = 30;
    /** 运行日志里 AI 响应的最大输出字数，超出标注总字数。 */
    static final int LOG_REPLY_MAX = 200;
    static final int MAX_PAGE_SIZE = 50;

    private static final int MAX_KIND = 32;
    private static final int MAX_STATUS = 16;
    private static final int MAX_PROVIDER = 32;
    private static final int MAX_MODEL = 128;
    private static final int MAX_SCOPE = 255;
    private static final int MAX_ERROR = 255;

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final String COLUMNS = """
             SELECT id,create_time,user_id,kind,input_scope,source_message_id,ai_config_id,provider,model,
                    status,error_msg,duration_ms,total_tokens,history_size,system_prompt,request_input,reply""";
    private static final Set<String> KINDS = Arrays.stream(Kind.values()).map(Enum::name).collect(Collectors.toUnmodifiableSet());
    private static final Set<String> STATUSES = Set.of("COMPLETED", "FAILED", "TIMED_OUT", "STOPPED");

    private final JdbcTemplate db;

    public AiRequestLogService(JdbcTemplate db) {
        this.db = db;
    }

    /** 一次调用的全部可记录字段。文本字段可超长，落库前统一截断。 */
    public record Entry(long userId, String kind, String inputScope, Long sourceMessageId, Long configId,
                        String provider, String model, String status, String error, long durationMs,
                        long tokens, int historySize, String systemPrompt, String input, String reply) {}

    /** 后台列表行，createTime 为北京时间字符串，便于前端直接展示。 */
    public record Row(long id, String createTime, long userId, String kind, String inputScope, Long sourceMessageId,
                      Long configId, String provider, String model, String status, String error, long durationMs,
                      long tokens, int historySize, String systemPrompt, String input, String reply) {}

    public record Page(List<Row> items, long total, int page, int size) {}

    /**
     * 先输出运行日志再落库：即使数据库写入失败，本次调用的运行记录仍然完整。
     * 任何异常都不向上抛，避免影响 AI 回复。
     */
    public void record(Entry entry) {
        if (entry == null) return;
        String kind = clip(entry.kind(), MAX_KIND);
        String status = clip(entry.status(), MAX_STATUS);
        String provider = clip(entry.provider(), MAX_PROVIDER);
        String model = clip(entry.model(), MAX_MODEL);
        runtimeLog(entry, kind, provider, model, status);
        try {
            db.update("""
                    INSERT INTO ai_request_log(create_time,user_id,kind,input_scope,source_message_id,ai_config_id,
                        provider,model,status,error_msg,duration_ms,total_tokens,history_size,
                        system_prompt,request_input,reply)
                    VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                    """, LocalDateTime.now(ZONE), entry.userId(), kind, clip(entry.inputScope(), MAX_SCOPE),
                    entry.sourceMessageId(), entry.configId(), provider, model, status, clip(entry.error(), MAX_ERROR),
                    entry.durationMs(), entry.tokens(), entry.historySize(),
                    truncate(entry.systemPrompt()), truncate(entry.input()), truncate(entry.reply()));
        } catch (RuntimeException e) {
            log.warn("Failed to persist AI request log: kind={} userId={} reason={}",
                    kind, entry.userId(), e.getClass().getSimpleName());
        }
    }

    private static void runtimeLog(Entry entry, String kind, String provider, String model, String status) {
        String line = "AI request kind={} userId={} provider={} model={} status={} tokens={} durationMs={} reply={}";
        Object[] values = {kind, entry.userId(), provider, model, status, entry.tokens(), entry.durationMs(),
                logReply(entry.reply())};
        if ("COMPLETED".equals(status)) log.info(line, values);
        else log.warn(line, values);
    }

    /**
     * 运行日志里的 AI 响应：换行转义为 \n 保持单行，只取前 {@value #LOG_REPLY_MAX} 字并标注总字数。
     * 用户输入不进运行日志。
     */
    static String logReply(String reply) {
        if (reply == null || reply.isBlank()) return "—";
        String text = reply.replace("\r\n", "\\n").replace("\r", "\\n").replace("\n", "\\n");
        if (text.length() <= LOG_REPLY_MAX) return text;
        int end = LOG_REPLY_MAX;
        if (Character.isHighSurrogate(text.charAt(end - 1))) end--;
        return text.substring(0, end) + "…(共" + reply.length() + "字)";
    }

    public Page list(int page, int size, String kind, String provider, String status, Long userId, String from, String to) {
        int safePage = Math.max(1, page);
        int safeSize = Math.min(Math.max(1, size), MAX_PAGE_SIZE);
        StringBuilder where = new StringBuilder(" FROM ai_request_log WHERE 1=1");
        List<Object> args = new ArrayList<>();
        if (notBlank(kind)) {
            String value = kind.strip();
            if (!KINDS.contains(value)) throw BusinessException.badRequest("调用类型无效");
            where.append(" AND kind=?");
            args.add(value);
        }
        if (notBlank(provider)) {
            where.append(" AND provider=?");
            args.add(clip(provider, MAX_PROVIDER));
        }
        if (notBlank(status)) {
            String value = status.strip();
            if (!STATUSES.contains(value)) throw BusinessException.badRequest("状态无效");
            where.append(" AND status=?");
            args.add(value);
        }
        if (userId != null) {
            if (userId <= 0) throw BusinessException.badRequest("用户 ID 无效");
            where.append(" AND user_id=?");
            args.add(userId);
        }
        LocalDate start = parseDate(from, "开始");
        LocalDate end = parseDate(to, "结束");
        if (start != null && end != null && start.isAfter(end)) throw BusinessException.badRequest("开始日期不能晚于结束日期");
        if (start != null) {
            where.append(" AND create_time>=?");
            args.add(start.atStartOfDay());
        }
        if (end != null) {
            where.append(" AND create_time<?");
            args.add(end.plusDays(1).atStartOfDay());
        }
        Long total = db.queryForObject("SELECT COUNT(*)" + where, Long.class, args.toArray());
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add(safeSize);
        pageArgs.add((long) (safePage - 1) * safeSize);
        List<Row> items = db.query(COLUMNS + where + " ORDER BY id DESC LIMIT ? OFFSET ?", MAPPER, pageArgs.toArray());
        return new Page(items, total == null ? 0 : total, safePage, safeSize);
    }

    public int deleteOlderThan(int days) {
        int removed = db.update("DELETE FROM ai_request_log WHERE create_time<?", LocalDateTime.now(ZONE).minusDays(days));
        if (removed > 0) log.info("Removed {} AI request log records older than {} days", removed, days);
        return removed;
    }

    /** 失败原因摘要：优先异常信息，没有信息时退化为异常类型名。 */
    static String summarize(Throwable error) {
        if (error == null) return null;
        String message = error.getMessage();
        return message == null || message.isBlank() ? error.getClass().getSimpleName() : message;
    }

    /** 按字符截断，避免把代理对拆成半个字符。 */
    static String truncate(String text) {
        if (text == null || text.length() <= MAX_TEXT) return text;
        int end = MAX_TEXT;
        if (Character.isHighSurrogate(text.charAt(end - 1))) end--;
        return text.substring(0, end);
    }

    private static String clip(String text, int max) {
        if (text == null) return null;
        String value = text.strip();
        if (value.isEmpty()) return null;
        if (value.length() <= max) return value;
        int end = max;
        if (Character.isHighSurrogate(value.charAt(end - 1))) end--;
        return value.substring(0, end);
    }

    private static boolean notBlank(String text) {
        return text != null && !text.isBlank();
    }

    private static LocalDate parseDate(String value, String label) {
        if (!notBlank(value)) return null;
        try {
            return LocalDate.parse(value.strip());
        } catch (DateTimeParseException e) {
            throw BusinessException.badRequest(label + "日期格式应为 YYYY-MM-DD");
        }
    }

    private static final RowMapper<Row> MAPPER = (ResultSet rs, int index) -> row(rs);

    private static Row row(ResultSet rs) throws SQLException {
        LocalDateTime created = rs.getObject("create_time", LocalDateTime.class);
        Long configId = rs.getObject("ai_config_id", Long.class);
        Long sourceMessageId = rs.getObject("source_message_id", Long.class);
        return new Row(rs.getLong("id"), created == null ? null : TIME.format(created), rs.getLong("user_id"),
                rs.getString("kind"), rs.getString("input_scope"), sourceMessageId, configId,
                rs.getString("provider"), rs.getString("model"), rs.getString("status"), rs.getString("error_msg"),
                rs.getLong("duration_ms"), rs.getLong("total_tokens"), rs.getInt("history_size"),
                rs.getString("system_prompt"), rs.getString("request_input"), rs.getString("reply"));
    }
}
