package com.wujie.im.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.wujie.im.entity.Channel;
import com.wujie.im.entity.ChannelAdminAction;
import com.wujie.im.exception.BusinessException;
import com.wujie.im.mapper.ChannelAdminActionMapper;
import com.wujie.im.mapper.ChannelMapper;
import com.wujie.im.websocket.WsHandler;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class AdminChannelService {
    public static final String NOTIFICATION_TYPE = "CHANNEL_MODERATION";
    public static final String VERSION_HEADER = "X-Channel-Moderation-Version";
    private static final String STATUS = "CASE WHEN c.deleted=1 THEN 'DISSOLVED' ELSE c.moderation_state END";
    private static final String CHANNEL_COLUMNS = """
        SELECT c.id, c.name, c.type, c.owner_id, c.moderation_version,
               CASE WHEN c.type='PUBLIC' THEN c.need_audit END AS need_audit,
               CASE WHEN c.type='PUBLIC' THEN c.create_time END AS create_time,
        """;
    private final NamedParameterJdbcTemplate queries;
    private final JdbcTemplate db;
    private final ChannelMapper channels;
    private final ChannelAdminActionMapper actions;
    private final ChannelService channelService;
    private final WsHandler ws;

    public record Page<T>(List<T> items, long total, int page, int size) {}
    public record ChannelRow(String id, String name, String type, String ownerId, long memberCount, String status,
        @JsonInclude(JsonInclude.Include.NON_NULL) Integer needAudit,
        @JsonInclude(JsonInclude.Include.NON_NULL) LocalDateTime createTime,
        @JsonInclude(JsonInclude.Include.NON_NULL) String description) {}
    public record Detail(ChannelRow item, long version) {}
    public record ActionInput(String action, String expectedVersion, String confirmChannelId,
                              String internalReason, String publicExplanation) {}
    public record Receipt(String actionId, String channelId, String status, String version, Instant occurredAt) {}
    public record AuditRow(String actionId, String channelId, String actorId, String origin, String action,
                           String fromStatus, String toStatus, String internalReason, String publicExplanation,
                           Instant occurredAt, String result) {}

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Page<ChannelRow> list(int page, int size, String id, String keyword, String type, String status, Integer needAudit) {
        MapSqlParameterSource params = pageParams(page, size);
        var where = new StringBuilder(" FROM channel c WHERE 1=1 ");
        if (id != null && !id.isBlank()) {
            where.append(" AND c.id=:id");
            params.addValue("id", parseNumber(id.strip(), false));
        }
        if (keyword != null && !keyword.isBlank()) {
            String key = keyword.strip();
            if (key.codePointCount(0, key.length()) > 100) throw invalid("搜索名称最多 100 字");
            params.addValue("keyword", "%" + key.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%");
            where.append(" AND c.name LIKE :keyword ESCAPE '!'");
        }
        filter(where, params, "c.type", "type", type, Set.of("PUBLIC", "PRIVATE"));
        filter(where, params, STATUS, "status", status, Set.of("ACTIVE", "SUSPENDED", "DISSOLVED"));
        if (needAudit != null) {
            if (needAudit < 0 || needAudit > 1 || "PRIVATE".equals(type)) throw invalid("审批筛选仅适用于公开频道");
            where.append(" AND c.type='PUBLIC' AND c.need_audit=:needAudit");
            params.addValue("needAudit", needAudit);
        }
        long total = queries.queryForObject("SELECT COUNT(*)" + where, params, Long.class);
        var rows = queries.query(CHANNEL_COLUMNS + STATUS + " AS status, NULL AS description" + where
                        + " ORDER BY c.create_time DESC,c.id DESC LIMIT :limit OFFSET :offset", params, this::detailRow);
        if (rows.isEmpty()) return new Page<>(List.of(), total, page, size);
        var ids = rows.stream().map(row -> Long.parseLong(row.item().id())).toList();
        var counts = new java.util.HashMap<String, Long>();
        queries.query("""
                SELECT channel_id, COUNT(*) AS member_count FROM channel_member
                WHERE deleted=0 AND channel_id IN (:ids) GROUP BY channel_id
                """, Map.of("ids", ids), rs -> { counts.put(rs.getString(1), rs.getLong(2)); });
        return new Page<>(rows.stream().map(row -> withCount(row.item(), counts.getOrDefault(row.item().id(), 0L))).toList(),
                total, page, size);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Detail detail(String id) {
        long channelId = parseNumber(id, false);
        Detail row = queries.query(CHANNEL_COLUMNS + STATUS + " AS status, "
                        + "CASE WHEN c.type='PUBLIC' THEN c.description END AS description FROM channel c WHERE c.id=:id",
                Map.of("id", channelId), this::detailRow).stream().findFirst().orElseThrow(AdminChannelService::notFound);
        long count = db.queryForObject("SELECT COUNT(*) FROM channel_member WHERE channel_id=? AND deleted=0", Long.class, channelId);
        return new Detail(withCount(row.item(), count), row.version());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Receipt apply(String id, long actor, String key, ActionInput input) {
        long channelId = parseNumber(id, false);
        if (key == null || !key.matches("[A-Za-z0-9_-]{1,64}")) throw invalid("缺少有效的处置请求编号");
        String action = input.action();
        if (action == null || !Set.of("SUSPEND", "RESTORE", "DISSOLVE").contains(action)) throw invalid("无效的频道处置动作");
        long expectedVersion = parseNumber(input.expectedVersion(), true);
        if ("DISSOLVE".equals(action) && !id.equals(input.confirmChannelId())) throw invalid("请确认频道 ID");
        String reason = requiredText(input.internalReason(), "内部处置原因");
        String explanation = requiredText(input.publicExplanation(), "对外说明");

        Channel channel = channels.lockById(channelId);
        if (channel == null) throw notFound();
        ChannelAdminAction prior = actions.selectOne(new LambdaQueryWrapper<ChannelAdminAction>()
                .eq(ChannelAdminAction::getChannelId, channelId).eq(ChannelAdminAction::getActorId, actor)
                .eq(ChannelAdminAction::getRequestKey, key));
        if (prior != null) {
            if (prior.getFromVersion() != expectedVersion || !action.equals(prior.getAction())
                    || !reason.equals(prior.getInternalReason()) || !explanation.equals(prior.getPublicExplanation())) {
                throw new BusinessException(409, "处置请求编号已用于其他内容", "CHANNEL_IDEMPOTENCY_CONFLICT");
            }
            return receipt(prior);
        }
        String status = channel.effectiveStatus();
        String next = switch (action) {
            case "SUSPEND" -> "ACTIVE".equals(status) ? "SUSPENDED" : null;
            case "RESTORE" -> "SUSPENDED".equals(status) ? "ACTIVE" : null;
            default -> "DISSOLVED".equals(status) ? null : "DISSOLVED";
        };
        if (next == null || channel.version() != expectedVersion) {
            throw new BusinessException(409, "频道状态已变化，请刷新后重新确认", "CHANNEL_STATE_CONFLICT");
        }

        List<Recipient> recipients = db.query("""
                SELECT m.user_id, u.role FROM channel_member m
                JOIN `user` u ON u.id=m.user_id AND u.deleted=0
                WHERE m.channel_id=? AND m.deleted=0
                """, (rs, row) -> new Recipient(rs.getLong(1), "ROBOT".equals(rs.getString(2))), channelId);
        if ("DISSOLVED".equals(next)) channelService.dissolveLocked(channelId);
        else channels.updateModeration(channelId, next, LocalDateTime.now());
        var record = channelService.recordAction(channel, actor, "PLATFORM", action, next, key, reason, explanation);
        String label = switch (action) {
            case "SUSPEND" -> "已暂停";
            case "RESTORE" -> "已恢复";
            default -> "已解散";
        };
        String title = "频道「" + Objects.toString(channel.getName(), "") + "」" + label;
        String shortTitle = title.codePointCount(0, title.length()) <= 512 ? title : title.substring(0, title.offsetByCodePoints(0, 511)) + "…";
        List<Object[]> notices = recipients.stream().filter(row -> !row.robot())
                .map(row -> new Object[]{row.id(), NOTIFICATION_TYPE, shortTitle, explanation, record.getId()}).toList();
        if (!notices.isEmpty()) {
            db.batchUpdate("""
                INSERT INTO notification(user_id,type,title,content,channel_admin_action_id,is_read,create_time,update_time,deleted)
                VALUES (?,?,?,?,?,0,NOW(6),NOW(6),0)
                """, notices);
        }
        publishAfterCommit(record, recipients);
        return receipt(record);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Page<AuditRow> audit(int page, int size, String channelId, String action, String origin) {
        MapSqlParameterSource params = pageParams(page, size);
        var where = new StringBuilder(" FROM channel_admin_action WHERE 1=1 ");
        if (channelId != null && !channelId.isBlank()) {
            where.append(" AND channel_id=:channelId");
            params.addValue("channelId", parseNumber(channelId, false));
        }
        filter(where, params, "action", "action", action, Set.of("SUSPEND", "RESTORE", "DISSOLVE"));
        filter(where, params, "origin", "origin", origin, Set.of("PLATFORM", "OWNER"));
        long total = queries.queryForObject("SELECT COUNT(*)" + where, params, Long.class);
        var rows = queries.query("""
                SELECT id,channel_id,actor_id,origin,action,from_state,to_state,internal_reason,public_explanation,occurred_at
                """ + where + " ORDER BY occurred_at DESC,id DESC LIMIT :limit OFFSET :offset", params,
                (rs, i) -> new AuditRow(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5),
                        rs.getString(6), rs.getString(7), rs.getString(8), rs.getString(9),
                        rs.getObject(10, LocalDateTime.class).toInstant(ZoneOffset.UTC), "SUCCESS"));
        return new Page<>(rows, total, page, size);
    }

    private record Recipient(long id, boolean robot) {}

    private void publishAfterCommit(ChannelAdminAction record, List<Recipient> recipients) {
        var payload = Map.of("channelId", record.getChannelId().toString(), "status", record.getToState(),
                "version", record.getToVersion().toString());
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                for (var recipient : recipients) {
                    try {
                        ws.sendToUser(recipient.id(), "channel_moderation_update", payload);
                        if ("DISSOLVED".equals(record.getToState())) {
                            ws.sendToUser(recipient.id(), "channel_member_update", Map.of("channelId", record.getChannelId(),
                                    "action", "DISSOLVED", "userId", recipient.id(), "memberCount", 0));
                        }
                        if (!recipient.robot()) ws.sendToUser(recipient.id(), "notification", Map.of("type", NOTIFICATION_TYPE));
                    } catch (RuntimeException e) {
                        log.warn("Unable to push channel moderation action {} to user {}", record.getId(), recipient.id(), e);
                    }
                }
            }
        });
    }

    private Detail detailRow(java.sql.ResultSet rs, int index) throws java.sql.SQLException {
        return new Detail(new ChannelRow(rs.getString("id"), rs.getString("name"), rs.getString("type"), rs.getString("owner_id"),
                0, rs.getString("status"), rs.getObject("need_audit", Integer.class),
                rs.getObject("create_time", LocalDateTime.class), rs.getString("description")), rs.getLong("moderation_version"));
    }

    private static ChannelRow withCount(ChannelRow row, long count) {
        return new ChannelRow(row.id(), row.name(), row.type(), row.ownerId(), count, row.status(), row.needAudit(), row.createTime(), row.description());
    }

    private static Receipt receipt(ChannelAdminAction record) {
        return new Receipt(record.getId().toString(), record.getChannelId().toString(), record.getToState(),
                record.getToVersion().toString(), record.getOccurredAt().toInstant(ZoneOffset.UTC));
    }

    private static long parseNumber(String value, boolean allowZero) {
        if (value != null && value.matches("0|[1-9][0-9]{0,18}")) {
            try {
                long parsed = Long.parseLong(value);
                if (allowZero || parsed > 0) return parsed;
            } catch (NumberFormatException ignored) { /* 范围校验走统一错误响应 */ }
        }
        throw invalid("无效的频道 ID 或版本");
    }

    private static String requiredText(String value, String label) {
        String text = Objects.toString(value, "").strip();
        if (text.isBlank() || text.codePointCount(0, text.length()) > 500) throw invalid(label + "须填写 1 至 500 字");
        return text;
    }

    private static MapSqlParameterSource pageParams(int page, int size) {
        if (page < 1 || size < 1 || size > 100) throw invalid("无效的分页参数");
        return new MapSqlParameterSource("limit", size).addValue("offset", (long) (page - 1) * size);
    }

    private static void filter(StringBuilder where, MapSqlParameterSource params, String column, String name,
                               String value, Set<String> allowed) {
        if (value == null || value.isBlank()) return;
        if (!allowed.contains(value)) throw invalid("无效的筛选参数");
        where.append(" AND ").append(column).append("=:").append(name);
        params.addValue(name, value);
    }

    private static BusinessException invalid(String message) {
        return new BusinessException(400, message, "INVALID_CHANNEL_ACTION");
    }

    private static BusinessException notFound() {
        return new BusinessException(404, "频道不存在", "CHANNEL_NOT_FOUND");
    }
}
