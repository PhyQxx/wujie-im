package com.wujie.im.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wujie.im.entity.AiConfig;
import com.wujie.im.entity.Conversation;
import com.wujie.im.exception.BusinessException;
import com.wujie.im.service.growth.GrowthSettings;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Service
public class ChannelDiscussionSummaryService {
    private static final TypeReference<List<Long>> SOURCE_IDS = new TypeReference<>() {};
    private final ChannelService channels;
    private final DesktopSummaryService engine;
    private final GrowthSettings growth;
    private final JdbcTemplate db;
    private final NamedParameterJdbcTemplate named;
    private final ObjectMapper json;
    private final TransactionTemplate transaction;

    public ChannelDiscussionSummaryService(ChannelService channels, DesktopSummaryService engine, GrowthSettings growth,
            JdbcTemplate db, NamedParameterJdbcTemplate named, ObjectMapper json, PlatformTransactionManager manager) {
        this.channels = channels;
        this.engine = engine;
        this.growth = growth;
        this.db = db;
        this.named = named;
        this.json = json;
        this.transaction = new TransactionTemplate(manager);
        this.transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    public record View(boolean enabled, boolean canGenerate, Published latest) {}
    public record Published(String id, Instant completedAt, DesktopSummaryService.Summary summary) {}
    private record Stored(long id, String state, List<Long> sources, String json, LocalDateTime createdAt, LocalDateTime completedAt) {}
    private record Work(Stored stored, List<DesktopSummaryService.Source> sources) {}

    @Transactional(readOnly = true)
    public View view(long channelId, long viewer) {
        channels.requireChannelMember(channelId, viewer);
        var channel = channels.requireChannel(channelId);
        var conversation = conversation(channelId, viewer);
        boolean enabled = growth.enabled() && engine.configured() != null;
        boolean canGenerate = enabled && "ACTIVE".equals(channel.effectiveStatus())
                && ChannelService.canBroadcast(channels.getMemberRole(channelId, viewer));
        var results = db.query("""
                SELECT id,state,source_ids,summary_json,created_at,completed_at FROM channel_discussion_summary
                WHERE channel_id=? AND state='COMPLETE' ORDER BY id DESC LIMIT 1
                """, this::row, channelId);
        Stored latest = results.isEmpty() ? null : results.get(0);
        return new View(enabled, canGenerate, latest != null && sourcesVisible(conversation, latest.sources()) ? published(latest) : null);
    }

    public Published generate(long channelId, long actor, String requestId) {
        if (requestId == null || !requestId.matches("[A-Za-z0-9_-]{1,64}")) throw BusinessException.badRequest("小结请求编号无效");
        AiConfig config = growth.enabled() ? engine.configured() : null;
        if (config == null) throw new BusinessException(503, "频道小结需配置模型并启用 AI 额度");
        Work work = Objects.requireNonNull(transaction.execute(status -> prepare(channelId, actor, requestId)));
        if (work.sources().isEmpty()) return published(work.stored());
        long summaryId = work.stored().id();
        try {
            String billingKey = "channel:" + summaryId;
            var summary = engine.generate(actor, config, work.sources(), billingKey, "channel-discussion:" + channelId);
            if (summary.points().isEmpty() && summary.decisions().isEmpty() && summary.open().isEmpty()) {
                throw new BusinessException(502, "模型未生成带消息引用的小结");
            }
            return transaction.execute(status -> complete(channelId, actor, summaryId, work.stored().sources(), summary));
        } catch (RuntimeException ex) {
            db.update("UPDATE channel_discussion_summary SET state='FAILED' WHERE id=? AND state='RUNNING'", summaryId);
            throw ex;
        }
    }

    private Work prepare(long channelId, long actor, String requestId) {
        channels.lockActive(channelId);
        channels.requireChannelAdmin(channelId, actor);
        Conversation c = conversation(channelId, actor);
        Stored prior = find(channelId, actor, requestId);
        if (prior != null) {
            if ("COMPLETE".equals(prior.state()) && sourcesVisible(c, prior.sources())) return new Work(prior, List.of());
            if ("RUNNING".equals(prior.state()) && prior.createdAt().plusMinutes(5).isAfter(LocalDateTime.now(ZoneOffset.UTC))) {
                throw new BusinessException(409, "小结正在生成，请稍后查看", "CHANNEL_SUMMARY_PENDING");
            }
            throw new BusinessException(409, "该小结请求已结束，请重新生成", "CHANNEL_SUMMARY_FAILED");
        }
        // message.create_time 由应用按 JVM 时区写入，窗口下界必须同源（同群小结的传参方式）
        var sources = db.query("""
                SELECT m.id, LEFT(m.content,400) FROM message m JOIN conversation c ON c.id=m.conversation_id
                WHERE c.type='CHANNEL' AND c.type_id=? AND c.deleted=0 AND m.deleted=0 AND m.recall=0
                  AND m.id>? AND m.stream='DISCUSSION' AND m.content_type='TEXT'
                  AND m.create_time>=?
                  AND NOT EXISTS (SELECT 1 FROM message_asset a WHERE a.message_id=m.id AND a.attachment_id IS NOT NULL)
                ORDER BY m.id DESC LIMIT 100
                """, (rs, index) -> new DesktopSummaryService.Source(rs.getString(1), rs.getString(2)),
                channelId, c.historyCutoff(), LocalDateTime.now().minusHours(24));
        if (sources.isEmpty()) throw BusinessException.badRequest("最近 24 小时没有可总结的讨论消息");
        List<Long> ids = sources.stream().map(row -> Long.valueOf(row.id())).toList();
        db.update("""
                INSERT INTO channel_discussion_summary(channel_id,requester_id,request_id,state,source_ids,created_at)
                VALUES (?,?,?,'RUNNING',?,UTC_TIMESTAMP(6))
                """, channelId, actor, requestId, encode(ids));
        return new Work(find(channelId, actor, requestId), sources);
    }

    private Published complete(long channelId, long actor, long id, List<Long> sources, DesktopSummaryService.Summary summary) {
        channels.lockActive(channelId);
        channels.requireChannelAdmin(channelId, actor);
        if (!sourcesVisible(conversation(channelId, actor), sources)) throw BusinessException.forbidden("小结来源已不可查看");
        Instant now = Instant.now();
        db.update("""
                UPDATE channel_discussion_summary SET state='COMPLETE', summary_json=?, completed_at=?
                WHERE id=? AND state='RUNNING'
                """, encode(summary), LocalDateTime.ofInstant(now, ZoneOffset.UTC), id);
        return new Published(Long.toString(id), now, summary);
    }

    private boolean sourcesVisible(Conversation c, List<Long> ids) {
        if (ids.isEmpty()) return false;
        Integer available = named.queryForObject("""
                SELECT COUNT(*) FROM message m JOIN conversation source ON source.id=m.conversation_id
                WHERE source.type='CHANNEL' AND source.type_id=:channel AND source.deleted=0
                  AND m.deleted=0 AND m.recall=0 AND m.id>:cutoff AND m.id IN (:ids)
                """, Map.of("channel", c.getTypeId(), "cutoff", c.historyCutoff(), "ids", ids), Integer.class);
        return available != null && available == ids.size();
    }

    private Conversation conversation(long channel, long viewer) {
        Conversation c = channels.getChannelConversation(viewer, channel);
        if (c == null) throw BusinessException.forbidden("频道不可访问");
        return c;
    }

    private Stored find(long channel, long actor, String key) {
        var rows = db.query("""
                SELECT id,state,source_ids,summary_json,created_at,completed_at FROM channel_discussion_summary
                WHERE channel_id=? AND requester_id=? AND request_id=?
                """, this::row, channel, actor, key);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private Stored row(ResultSet row, int index) throws SQLException {
        try {
            return new Stored(row.getLong("id"), row.getString("state"), json.readValue(row.getString("source_ids"), SOURCE_IDS),
                    row.getString("summary_json"), row.getObject("created_at", LocalDateTime.class),
                    row.getObject("completed_at", LocalDateTime.class));
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("无法读取频道小结的来源", ex);
        }
    }

    private Published published(Stored stored) {
        try {
            return new Published(Long.toString(stored.id()), stored.completedAt().toInstant(ZoneOffset.UTC),
                    json.readValue(stored.json(), DesktopSummaryService.Summary.class));
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("无法读取频道小结", ex);
        }
    }

    private String encode(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("无法保存频道小结", ex);
        }
    }
}
