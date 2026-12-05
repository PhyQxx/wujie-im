package com.wujie.im.service;

import com.wujie.im.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class ChannelReportService {
    private static final Set<String> REASONS = Set.of("SPAM", "HARASSMENT", "UNSAFE", "OTHER");
    private static final Set<String> RESULTS = Set.of("RESOLVED", "DISMISSED");
    private static final String COLUMNS = """
            id, reporter_id, channel_id, message_id, reason, explanation, status, reviewer_id,
            resolution, created_at, resolved_at
            """;
    private final JdbcTemplate db;
    private final ChannelService channels;
    private final MessageService messages;

    public record Submission(String requestId, Long messageId, String reason, String explanation) {}
    public record Decision(String status, String resolution) {}
    public record Report(String id, String reporterId, String channelId, String messageId, String reason,
                         String explanation, String status, String reviewerId, String resolution,
                         LocalDateTime createdAt, LocalDateTime resolvedAt) {}
    public record Page(List<Report> items, String nextCursor) {}

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Report submit(long viewer, long channelId, Submission input) {
        if (input.requestId() == null || !input.requestId().matches("[A-Za-z0-9_-]{1,64}")
                || input.reason() == null || !REASONS.contains(input.reason())) {
            throw BusinessException.badRequest("请选择举报原因，或重新打开举报表单");
        }
        String explanation = text(input.explanation());
        Report prior = byRequest(viewer, input.requestId());
        if (prior != null) return sameSubmission(prior, channelId, input, explanation);
        channels.lockAvailable(channelId);
        channels.requireChannelMember(channelId, viewer);
        if (input.messageId() != null) {
            var conversation = channels.getChannelConversation(viewer, channelId);
            if (conversation == null) throw BusinessException.forbidden("消息不可查看");
            var message = messages.requireMessageInConversation(conversation, input.messageId());
            if (Integer.valueOf(1).equals(message.getRecall())) throw BusinessException.forbidden("消息不可查看");
        }
        db.update("""
                INSERT INTO channel_report(reporter_id,channel_id,message_id,request_id,reason,explanation,created_at)
                VALUES (?,?,?,?,?,?,UTC_TIMESTAMP(6)) ON DUPLICATE KEY UPDATE id=id
                """, viewer, channelId, input.messageId(), input.requestId(), input.reason(), explanation);
        return sameSubmission(byRequest(viewer, input.requestId()), channelId, input, explanation);
    }

    private Report sameSubmission(Report report, long channelId, Submission input, String explanation) {
        if (!Long.toString(channelId).equals(report.channelId())
                || !Objects.equals(Objects.toString(input.messageId(), null), report.messageId())
                || !input.reason().equals(report.reason()) || !Objects.equals(explanation, report.explanation())) {
            throw new BusinessException(409, "该举报编号已用于其他内容");
        }
        return report;
    }

    private Report byRequest(long reporter, String requestId) {
        var rows = db.query("SELECT " + COLUMNS + " FROM channel_report WHERE reporter_id=? AND request_id=?",
                this::row, reporter, requestId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public Page mine(long viewer, Long before) {
        var rows = db.query("SELECT " + COLUMNS + " FROM channel_report WHERE reporter_id=? AND id<? ORDER BY id DESC LIMIT 31",
                this::row, viewer, cursor(before));
        return page(rows.stream().map(row -> new Report(row.id(), null, row.channelId(), row.messageId(), row.reason(),
                row.explanation(), row.status(), null, row.resolution(), row.createdAt(), row.resolvedAt())).toList());
    }

    public Page reviewQueue(String status, Long before) {
        if (status != null && !"PENDING".equals(status) && !RESULTS.contains(status)) {
            throw BusinessException.badRequest("举报状态无效");
        }
        return page(db.query("SELECT " + COLUMNS + " FROM channel_report WHERE id<? AND (? IS NULL OR status=?) ORDER BY id DESC LIMIT 31",
                this::row, cursor(before), status, status));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void resolve(long reportId, long reviewer, Decision decision) {
        if (decision.status() == null || !RESULTS.contains(decision.status())) throw BusinessException.badRequest("请选择处理结果");
        String explanation = text(decision.resolution());
        if (explanation == null) throw BusinessException.badRequest("请填写处理说明");
        int changed = db.update("""
                UPDATE channel_report SET status=?, reviewer_id=?, resolution=?, resolved_at=UTC_TIMESTAMP(6)
                WHERE id=? AND status='PENDING'
                """, decision.status(), reviewer, explanation, reportId);
        if (changed == 1) return;
        var rows = db.query("SELECT " + COLUMNS + " FROM channel_report WHERE id=?", this::row, reportId);
        if (rows.isEmpty()) throw new BusinessException(404, "举报不存在");
        Report result = rows.get(0);
        if (!decision.status().equals(result.status()) || !explanation.equals(result.resolution())) {
            throw new BusinessException(409, "举报已由其他管理员处理");
        }
    }

    private Report row(ResultSet row, int index) throws SQLException {
        return new Report(row.getString("id"), row.getString("reporter_id"), row.getString("channel_id"),
                row.getString("message_id"), row.getString("reason"), row.getString("explanation"),
                row.getString("status"), row.getString("reviewer_id"), row.getString("resolution"),
                row.getObject("created_at", LocalDateTime.class), row.getObject("resolved_at", LocalDateTime.class));
    }

    private static String text(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String value = raw.strip();
        if (value.length() > 500) throw BusinessException.badRequest("说明最多 500 字");
        return value;
    }

    private static long cursor(Long value) {
        if (value == null) return Long.MAX_VALUE;
        if (value < 1) throw BusinessException.badRequest("分页游标无效");
        return value;
    }

    private static Page page(List<Report> rows) {
        if (rows.size() <= 30) return new Page(rows, null);
        return new Page(rows.subList(0, 30), rows.get(29).id());
    }
}
