package com.wujie.im.service;

import com.wujie.im.common.Constants;
import com.wujie.im.exception.BusinessException;
import com.wujie.im.mapper.ChannelMapper;
import com.wujie.im.websocket.WsHandler;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class ChannelBroadcastPlanService {
    private final JdbcTemplate db;
    private final ChannelMapper channelMapper;
    private final ChannelService channels;
    private final MessageService messages;
    private final NotificationService notifications;
    private final WsHandler ws;

    public record Input(String requestId, String content, String contentType, Instant dueAt) {}
    public record Change(String action, Integer version, String content, String contentType, Instant dueAt) {}
    public record Plan(String id, String channelId, String creatorId, String content, String contentType,
                       String state, Instant dueAt, String messageId, String errorText, int version) {}
    public record Page(List<Plan> items, String nextCursor) {}

    public Page list(long channelId, long actor, Long before) {
        channels.requireChannelMember(channelId, actor);
        channels.requireChannelAdmin(channelId, actor);
        var rows = db.query("""
                SELECT * FROM channel_broadcast_plan WHERE channel_id=? AND id<? ORDER BY id DESC LIMIT 31
                """, this::row, channelId, before == null ? Long.MAX_VALUE : before);
        if (rows.size() <= 30) return new Page(rows, null);
        return new Page(rows.subList(0, 30), rows.get(29).id());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Plan create(long channelId, long actor, Input input) {
        channels.lockActive(channelId);
        channels.requireChannelAdmin(channelId, actor);
        if (input.requestId() == null || !input.requestId().matches("[A-Za-z0-9_-]{1,64}")) {
            throw BusinessException.badRequest("请重新打开广播计划表单");
        }
        var prior = byRequest(channelId, actor, input.requestId());
        if (prior != null) return prior;
        validate(input.content(), input.contentType(), input.dueAt());
        db.update("""
                INSERT INTO channel_broadcast_plan(channel_id,creator_id,request_id,content,content_type,state,due_at)
                VALUES (?,?,?,?,?,?,?)
                """, channelId, actor, input.requestId(), input.content(), input.contentType(),
                input.dueAt() == null ? "DRAFT" : "SCHEDULED", utc(input.dueAt()));
        return byRequest(channelId, actor, input.requestId());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Plan change(long channelId, long actor, long planId, Change input) {
        var channel = channels.lockAvailable(channelId);
        channels.requireChannelAdmin(channelId, actor);
        Plan plan = lock(planId);
        if (plan == null || !Long.toString(channelId).equals(plan.channelId())) throw new BusinessException(404, "广播计划不可访问");
        boolean creator = Long.toString(actor).equals(plan.creatorId());
        if ("CANCEL".equals(input.action()) && (creator || Objects.equals(channel.getOwnerId(), actor))) {
            if ("CANCELLED".equals(plan.state())) return plan;
            checkVersion(plan, input.version());
            if ("SENT".equals(plan.state())) throw new BusinessException(409, "广播已发布");
            db.update("UPDATE channel_broadcast_plan SET state='CANCELLED',version=version+1 WHERE id=?", planId);
        } else {
            ChannelService.requireActive(channel);
            if (!creator) throw BusinessException.forbidden("只有计划创建者可以编辑和重发");
            checkVersion(plan, input.version());
            if (!"SAVE".equals(input.action()) || "SENT".equals(plan.state())) {
                throw new BusinessException(409, "广播计划的当前状态无法编辑");
            }
            validate(input.content(), input.contentType(), input.dueAt());
            db.update("""
                    UPDATE channel_broadcast_plan SET content=?,content_type=?,due_at=?,state=?,error_text=NULL,version=version+1
                    WHERE id=?
                    """, input.content(), input.contentType(), utc(input.dueAt()), input.dueAt() == null ? "DRAFT" : "SCHEDULED", planId);
        }
        return lock(planId);
    }

    List<long[]> due() {
        return db.query("""
                SELECT id,channel_id FROM channel_broadcast_plan WHERE state='SCHEDULED' AND due_at<=UTC_TIMESTAMP(6)
                ORDER BY due_at,id LIMIT 25
                """, (row, i) -> new long[]{row.getLong(1), row.getLong(2)});
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void publishDue(long planId, long channelId) {
        var channel = channelMapper.lockById(channelId);
        Plan plan = lock(planId);
        if (plan == null || !"SCHEDULED".equals(plan.state()) || plan.dueAt().isAfter(Instant.now())) return;
        long creator = Long.parseLong(plan.creatorId());
        String failure = null;
        if (channel == null || "DISSOLVED".equals(channel.effectiveStatus())) failure = "频道已解散";
        else if ("SUSPENDED".equals(channel.effectiveStatus())) failure = "频道已暂停";
        else if (!ChannelService.canBroadcast(channels.getMemberRole(channelId, creator))) failure = "创建者已失去广播发布权限";
        var conversation = failure == null ? channels.getChannelConversation(creator, channelId) : null;
        if (failure == null && conversation == null) failure = "发布者会话不可用";
        if (failure != null) {
            db.update("UPDATE channel_broadcast_plan SET state='FAILED',error_text=?,version=version+1 WHERE id=?", failure, planId);
            String channelLabel = channel == null ? "频道 " + channelId : "「" + channel.getName() + "」";
            notifications.sendNotification(creator, "CHANNEL_PLAN_FAILED", "频道广播未发布", channelLabel + "的广播计划未发布。" + failure, null);
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    ws.sendToUser(creator, "notification", Map.of("type", "CHANNEL_PLAN_FAILED"));
                }
            });
            return;
        }
        var message = messages.sendMessage(creator, conversation.getId(), plan.content(), plan.contentType(), null,
                null, List.of(), null, Constants.STREAM_BROADCAST);
        db.update("UPDATE channel_broadcast_plan SET state='SENT',message_id=?,version=version+1 WHERE id=?", message.getId(), planId);
    }

    private Plan byRequest(long channelId, long creator, String requestId) {
        var rows = db.query("SELECT * FROM channel_broadcast_plan WHERE channel_id=? AND creator_id=? AND request_id=?",
                this::row, channelId, creator, requestId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private Plan lock(long id) {
        var rows = db.query("SELECT * FROM channel_broadcast_plan WHERE id=? FOR UPDATE", this::row, id);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private Plan row(ResultSet row, int index) throws SQLException {
        LocalDateTime due = row.getObject("due_at", LocalDateTime.class);
        return new Plan(row.getString("id"), row.getString("channel_id"), row.getString("creator_id"),
                row.getString("content"), row.getString("content_type"), row.getString("state"),
                due == null ? null : due.toInstant(ZoneOffset.UTC), row.getString("message_id"),
                row.getString("error_text"), row.getInt("version"));
    }

    private static void validate(String content, String type, Instant due) {
        if (content == null || content.isBlank() || !("TEXT".equals(type) || "CODE".equals(type))
                || content.length() > ("CODE".equals(type) ? 8000 : 2000)) {
            throw BusinessException.badRequest("请输入有效的文本或代码");
        }
        if (due != null && (!due.isAfter(Instant.now()) || due.isAfter(Instant.parse("9999-12-31T00:00:00Z")))) {
            throw BusinessException.badRequest("发布时间必须晚于当前时间");
        }
    }

    private static void checkVersion(Plan plan, Integer expected) {
        if (!Objects.equals(plan.version(), expected)) throw new BusinessException(409, "广播计划已变化，请刷新后重试");
    }

    private static LocalDateTime utc(Instant instant) {
        return instant == null ? null : LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    }
}
