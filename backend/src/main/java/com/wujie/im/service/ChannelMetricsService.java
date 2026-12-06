package com.wujie.im.service;

import com.wujie.im.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class ChannelMetricsService {
    private final JdbcTemplate db;
    private final ChannelService channels;

    public record Metrics(int days, long joined, long left, long broadcastReads, long discussionMessages) {}

    @Transactional(readOnly = true)
    public Metrics metrics(long channelId, long actor, int days) {
        if (days != 7 && days != 30) throw BusinessException.badRequest("仅支持最近 7 天或 30 天");
        channels.requireChannelMember(channelId, actor);
        channels.requireChannelAdmin(channelId, actor);
        // message.create_time 由应用按 JVM 时区写入，窗口下界必须同源；用数据库 CURRENT_TIMESTAMP 会在库与应用时区不一致时偏移
        LocalDateTime since = LocalDateTime.now().minusDays(days);
        var membership = db.queryForObject("""
                SELECT COUNT(CASE WHEN action='JOIN' THEN 1 END),
                       COUNT(CASE WHEN action IN ('LEAVE','REMOVED') THEN 1 END)
                FROM channel_membership_event WHERE channel_id=? AND occurred_at>=UTC_TIMESTAMP(6) - INTERVAL ? DAY
                """, (row, i) -> new long[]{row.getLong(1), row.getLong(2)}, channelId, days);
        long discussion = db.queryForObject("""
                SELECT COUNT(*) FROM message m JOIN conversation c ON c.id=m.conversation_id AND c.deleted=0
                WHERE c.type='CHANNEL' AND c.type_id=? AND m.deleted=0 AND m.recall=0
                  AND m.stream='DISCUSSION' AND m.create_time>=?
                """, Long.class, channelId, since);
        long reads = db.queryForObject("""
                SELECT COUNT(*) FROM message m
                JOIN conversation source ON source.id=m.conversation_id AND source.deleted=0
                JOIN conversation target ON target.type='CHANNEL' AND target.type_id=source.type_id AND target.deleted=0
                JOIN channel_member cm ON cm.channel_id=target.type_id AND cm.user_id=target.user_id AND cm.deleted=0
                JOIN `user` u ON u.id=cm.user_id AND u.deleted=0 AND COALESCE(u.role,'')<>'ROBOT'
                JOIN message_read r ON r.conversation_id=target.id AND r.user_id=target.user_id
                    AND r.stream='BROADCAST' AND r.last_read_id>=m.id
                WHERE source.type='CHANNEL' AND source.type_id=? AND m.deleted=0 AND m.recall=0
                  AND m.stream='BROADCAST' AND COALESCE(m.content_type,'')<>'SYSTEM' AND m.sender_id<>target.user_id
                  AND m.create_time>=?
                """, Long.class, channelId, since);
        return new Metrics(days, membership[0], membership[1], reads, discussion);
    }
}
