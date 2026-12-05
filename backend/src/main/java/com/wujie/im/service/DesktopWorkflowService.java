package com.wujie.im.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wujie.im.entity.Conversation;
import com.wujie.im.entity.Message;
import com.wujie.im.exception.BusinessException;
import com.wujie.im.websocket.WsHandler;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.*;
import java.util.*;

@Service
@RequiredArgsConstructor
public class DesktopWorkflowService {
    @org.springframework.beans.factory.annotation.Autowired private com.wujie.im.service.sticker.StickerMessages stickers;
    private final ConversationService conversations;
    private final MessageService messages;
    private final DesktopAttachmentService attachments;
    private final GroupService groups;
    private final ChannelService channels;
    private final NotificationService notifications;
    private final WsHandler ws;
    private final JdbcTemplate db;
    private final ObjectMapper json;

    public void validateMentions(Conversation conversation, long sender, String raw) {
        JsonNode meta = metadata(raw);
        if (!meta.path("atAll").asBoolean()) return;
        var member = groups.getMemberRole(conversation.getTypeId(), sender);
        if (member == null || !Set.of("OWNER", "ADMIN").contains(member.getRole())) {
            throw BusinessException.forbidden("只有群主和管理员可以提及全体成员");
        }
        db.queryForList("SELECT id FROM group_info WHERE id=? FOR UPDATE", Long.class, conversation.getTypeId());
        Long recent = db.queryForObject("""
            SELECT COUNT(*) FROM message m JOIN conversation c ON c.id=m.conversation_id
            WHERE c.type='GROUP' AND c.type_id=? AND m.sender_id=? AND m.create_time>=NOW() - INTERVAL 1 MINUTE
            AND CASE WHEN JSON_VALID(m.meta) THEN JSON_EXTRACT(m.meta,'$.atAll') = TRUE ELSE FALSE END
            """, Long.class, conversation.getTypeId(), sender);
        if (recent != null && recent > 0) throw new BusinessException(429, "每分钟可提及全体成员一次");
    }

    public void recordMentions(Conversation conversation, Message message) {
        JsonNode meta = metadata(message.getMeta());
        boolean all = meta.path("atAll").asBoolean();
        JsonNode list = meta.path("atUserIds");
        if (!all && !list.isArray()) return;
        var explicit = new HashSet<Long>();
        list.forEach(node -> { if (node.canConvertToLong()) explicit.add(node.asLong()); });
        var recipients = "CHANNEL".equals(conversation.getType())
                ? channels.getMembers(conversation.getTypeId()).stream().map(row -> row.getUserId()).toList()
                : groups.getGroupMemberIds(conversation.getTypeId());
        for (var member : recipients) {
            if (member.equals(message.getSenderId()) || (!all && !explicit.contains(member))) continue;
            db.update("INSERT IGNORE INTO message_mention(message_id,user_id,conversation_id) VALUES (?,?,?)",
                    message.getId(), member, conversation.getId());
        }
    }

    public record Mention(String messageId, String conversationId, String group, String sender,
                          String preview, boolean handled, String channelId) {}
    public record Reminder(String id, String conversationId, String messageId, Instant dueAt, String state, int version) {}

    public List<Mention> mentions(long user, Boolean handled, Long groupId, Long before) {
        return db.query("""
            SELECT DISTINCT mm.message_id, target.id, COALESCE(g.name,ch.name), COALESCE(NULLIF(up.nickname,''),u.username,'用户'),
                   LEFT(m.content,200), mm.handled, ch.id
            FROM message_mention mm JOIN message m ON m.id=mm.message_id AND m.deleted=0 AND m.recall=0
            JOIN conversation source ON source.id=mm.conversation_id AND source.deleted=0
            JOIN conversation target ON target.type=source.type AND target.type_id=source.type_id AND target.user_id=mm.user_id AND target.deleted=0
            LEFT JOIN group_member gm ON target.type='GROUP' AND gm.group_id=target.type_id AND gm.user_id=mm.user_id AND gm.deleted=0
            LEFT JOIN group_info g ON g.id=gm.group_id AND g.deleted=0
            LEFT JOIN channel_member cm ON target.type='CHANNEL' AND cm.channel_id=target.type_id AND cm.user_id=mm.user_id AND cm.deleted=0
            LEFT JOIN channel ch ON ch.id=cm.channel_id AND ch.deleted=0 AND m.stream='DISCUSSION'
            LEFT JOIN `user` u ON u.id=m.sender_id
            LEFT JOIN user_profile up ON up.user_id=u.id
            WHERE mm.user_id=? AND mm.message_id>target.history_cleared_through
              AND (g.id IS NOT NULL OR ch.id IS NOT NULL)
              AND (? IS NULL OR mm.handled=?) AND (? IS NULL OR g.id=?) AND mm.message_id<?
            ORDER BY mm.message_id DESC LIMIT 30
            """, (rs, row) -> new Mention(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4),
                rs.getString(5), rs.getBoolean(6), rs.getString(7)), user, handled, handled, groupId, groupId, before == null ? Long.MAX_VALUE : before);
    }

    @Transactional
    public void handleMentions(long user, List<Long> ids, boolean handled) {
        if (ids == null || ids.isEmpty() || ids.size() > 100) throw BusinessException.badRequest("请选择 1 到 100 条提及");
        db.batchUpdate("UPDATE message_mention SET handled=? WHERE user_id=? AND message_id=?", ids, 100,
                (stmt, id) -> { stmt.setBoolean(1, handled); stmt.setLong(2, user); stmt.setLong(3, id); });
    }

    @Transactional(isolation = org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public List<String> forward(long user, long sourceId, long targetId, List<Long> ids, String mode, String requestId) {
        validRequest(requestId);
        if (ids == null || ids.isEmpty() || ids.size() > 30 || new HashSet<>(ids).size() != ids.size()
                || !Set.of("MERGED", "INDIVIDUAL").contains(Objects.toString(mode, ""))) {
            throw BusinessException.badRequest("请选择 1 到 30 条消息及转发方式");
        }
        Conversation target = conversations.requireAccess(user, targetId);
        Conversation source = conversations.requireAccess(user, sourceId);
        var channelConversations = java.util.stream.Stream.of(source, target)
                .filter(row -> "CHANNEL".equals(row.getType()))
                .sorted(Comparator.comparing(Conversation::getTypeId)).toList();
        channelConversations.forEach(row -> conversations.lockChannelConversation(user, row.getId(), row.getId() == targetId));
        // Serialize all writes for this target, including retries.
        db.queryForList("SELECT id FROM conversation WHERE id=? FOR UPDATE", Long.class, target.getId());
        String prefix = "forward-" + requestId + "-";
        int expected = "MERGED".equals(mode) ? 1 : ids.size();
        var existing = new ArrayList<String>();
        for (int i = 0; i < expected; i++) {
            existing.addAll(db.queryForList("""
                SELECT CAST(id AS CHAR) FROM message WHERE conversation_id=? AND sender_id=?
                AND JSON_UNQUOTE(JSON_EXTRACT(CASE WHEN JSON_VALID(meta) THEN meta ELSE '{}' END,'$.clientMsgId'))=?
                """, String.class, targetId, user, prefix + i));
        }
        if (existing.size() == expected) return existing;
        List<Message> sorted = ids.stream().map(id -> requireActive(source, id)).sorted(Comparator.comparing(Message::getId)).toList();
        List<Map<String, Object>> snapshots = new ArrayList<>();
        var stickerReferences = new HashMap<Long, com.wujie.im.service.sticker.StickerMessages.Reference>();
        var stickerSources = sorted.stream().filter(m -> "STICKER".equals(m.getContentType()))
                .sorted(Comparator.comparing((Message m) -> java.util.Optional.ofNullable(stickers.reference(m.getId(), 0).pack()).orElse(0L)))
                .toList();
        for (Message entry : stickerSources) stickerReferences.put(entry.getId(), stickers.prepareForward(user, entry));
        var attachedByMessage = new HashMap<Long, List<DesktopAttachmentService.ManagedAsset>>();
        for (Message original : sorted) {
            var managed = attachments.managed(original.getId());
            attachedByMessage.put(original.getId(), managed);
            if (managed.isEmpty() && !Set.of("TEXT", "AI", "STICKER").contains(Objects.toString(original.getContentType(), ""))) {
                throw BusinessException.badRequest("所选消息包含当前不可转发的类型");
            }
            if (metadata(original.getMeta()).has("forwardItems")) throw BusinessException.badRequest("合并记录无法再次转发");
            var snapshot = new LinkedHashMap<>(snapshot(original));
            var reference = stickerReferences.get(original.getId());
            if (reference != null) {
                snapshot.put("stickerOrdinal", snapshots.size());
                snapshot.put("stickerPackId", reference.pack());
            }
            snapshots.add(snapshot);
        }
        attachments.lockForwardedAttachments(attachedByMessage.values().stream().flatMap(List::stream)
                .map(DesktopAttachmentService.ManagedAsset::id).toList());
        List<String> result = new ArrayList<>();
        for (int i = 0; i < expected; i++) {
            boolean merged = "MERGED".equals(mode);
            var original = sorted.get(i);
            var meta = json.createObjectNode().put("clientMsgId", prefix + i).put("forwarded", true);
            if (merged) meta.set("forwardItems", json.valueToTree(snapshots));
            else meta.set("sourceName", json.valueToTree(snapshots.get(i).get("sender")));
            var sticker = merged ? null : stickerReferences.get(original.getId());
            Message created = messages.sendMessage(user, targetId, merged ? "聊天记录 · " + sorted.size() + " 条" : original.getContent(),
                    sticker == null ? "TEXT" : "STICKER", meta.toString(), null, List.of(), sticker == null ? null : sticker.item());
            if (merged) {
                for (int slot = 0; slot < sorted.size(); slot++) {
                    var reference = stickerReferences.get(sorted.get(slot).getId());
                    if (reference != null) stickers.attach(user, created.getId(), slot, reference);
                }
            }
            List<Message> sources = merged ? sorted : List.of(original);
            int ordinal = 0;
            for (Message item : sources) {
                for (var asset : attachedByMessage.get(item.getId())) {
                    db.update("""
                        INSERT INTO message_asset(message_id,ordinal,kind,attachment_id,name,size_bytes)
                        VALUES (?,?,?,?,?,?)
                        """, created.getId(), ordinal++, asset.kind(), asset.id(), asset.name(), asset.size());
                }
            }
            if (ordinal > 0) messages.setManagedAttachmentMeta(created);
            result.add(created.getId().toString());
        }
        return result;
    }

    private Map<String, Object> snapshot(Message message) {
        List<String> names = db.queryForList("""
            SELECT COALESCE(NULLIF(p.nickname,''),u.username) FROM `user` u LEFT JOIN user_profile p ON p.user_id=u.id
            WHERE u.id=? LIMIT 1
            """, String.class, message.getSenderId());
        return Map.of("sender", names.isEmpty() ? "用户" : names.get(0), "time", Objects.toString(message.getCreateTime(),""),
                "text", Objects.toString(message.getContent(),""));
    }

    @Transactional
    public Reminder createReminder(long user, long conversationId, long messageId, Instant due, String requestId) {
        validRequest(requestId);
        db.queryForList("SELECT id FROM `user` WHERE id=? FOR UPDATE", Long.class, user);
        var existing = db.query("SELECT * FROM message_reminder WHERE user_id=? AND request_id=?", this::reminderRow, user, requestId);
        if (!existing.isEmpty()) return existing.get(0);
        validateTime(due);
        requireActive(conversations.requireAccess(user, conversationId), messageId);
        db.update("""
            INSERT INTO message_reminder(user_id,conversation_id,message_id,request_id,due_at,state)
            VALUES (?,?,?,?,?,'PENDING')
            """, user, conversationId, messageId, requestId, LocalDateTime.ofInstant(due, ZoneOffset.UTC));
        return db.queryForObject("SELECT * FROM message_reminder WHERE user_id=? AND request_id=?", this::reminderRow, user, requestId);
    }

    public List<Reminder> reminders(long user, Long before) {
        return db.query("""
            SELECT r.* FROM message_reminder r JOIN conversation c ON c.id=r.conversation_id
            WHERE r.user_id=? AND r.id<? AND r.state IN ('PENDING','FIRED')
              AND c.deleted=0 AND r.message_id>c.history_cleared_through ORDER BY r.id DESC LIMIT 30
            """, this::reminderRow, user, before == null ? Long.MAX_VALUE : before);
    }

    @Transactional
    public void updateReminder(long user, long id, int version, String action, Instant due) {
        String state = switch (Objects.toString(action, "")) {
            case "RESCHEDULE" -> { validateTime(due); yield "PENDING"; }
            case "COMPLETE" -> "DONE";
            case "CANCEL" -> "CANCELLED";
            default -> throw BusinessException.badRequest("未知提醒动作");
        };
        LocalDateTime date = due == null ? null : LocalDateTime.ofInstant(due, ZoneOffset.UTC);
        int changed = db.update("""
            UPDATE message_reminder SET state=?, due_at=COALESCE(?,due_at), version=version+1
            WHERE id=? AND user_id=? AND version=? AND state IN ('PENDING','FIRED')
            """, state, date, id, user, version);
        if (changed == 0) throw new BusinessException(409, "提醒已变更，请刷新后重试");
    }

    @Transactional
    public void triggerReminders() {
        var rows = db.query("""
            SELECT * FROM message_reminder WHERE state='PENDING' AND due_at<=UTC_TIMESTAMP(6)
            ORDER BY due_at LIMIT 50 FOR UPDATE SKIP LOCKED
            """, (rs, index) -> Map.entry(rs.getLong("user_id"), reminderRow(rs, index)));
        for (var entry : rows) {
            long user = entry.getKey();
            Reminder reminder = entry.getValue();
            try {
                requireActive(conversations.requireAccess(user, Long.parseLong(reminder.conversationId())), Long.parseLong(reminder.messageId()));
            } catch (BusinessException ex) {
                db.update("UPDATE message_reminder SET state='CANCELLED', version=version+1 WHERE id=?", reminder.id());
                continue;
            }
            notifications.sendNotification(user, "MESSAGE_REMINDER", "消息提醒", "有一条消息待处理", Long.parseLong(reminder.id()));
            db.update("UPDATE message_reminder SET state='FIRED', version=version+1 WHERE id=?", reminder.id());
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() { ws.sendToUser(user, "message_reminder", Map.of("id", reminder.id())); }
            });
        }
    }

    public Reminder reminder(long user, long id) {
        var rows = db.query("""
            SELECT r.* FROM message_reminder r JOIN conversation c ON c.id=r.conversation_id
            WHERE r.id=? AND r.user_id=? AND c.deleted=0 AND r.message_id>c.history_cleared_through
            """, this::reminderRow, id, user);
        if (rows.isEmpty()) throw BusinessException.notFound("提醒不存在");
        return rows.get(0);
    }

    private Reminder reminderRow(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        return new Reminder(rs.getString("id"), rs.getString("conversation_id"), rs.getString("message_id"),
                rs.getObject("due_at", LocalDateTime.class).toInstant(ZoneOffset.UTC), rs.getString("state"), rs.getInt("version"));
    }

    private Message requireActive(Conversation source, Long id) {
        Message message = messages.requireMessageInConversation(source, id);
        if (Objects.equals(message.getRecall(), 1)) throw BusinessException.forbidden("消息已撤回");
        return message;
    }

    private static void validRequest(String id) {
        if (id == null || !id.matches("[a-zA-Z0-9_-]{1,48}")) throw BusinessException.badRequest("请求编号无效");
    }

    private static void validateTime(Instant due) {
        Instant now = Instant.now();
        if (due == null || !due.isAfter(now) || due.isAfter(now.plus(Duration.ofDays(366)))) {
            throw BusinessException.badRequest("提醒时间须在未来一年内");
        }
    }

    private JsonNode metadata(String raw) {
        if (raw != null) {
            try { return Optional.ofNullable(json.readTree(raw)).orElseGet(json::createObjectNode); } catch (Exception ignored) { }
        }
        return json.createObjectNode();
    }
}
