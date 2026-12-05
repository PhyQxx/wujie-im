package com.wujie.im.service;

import com.wujie.im.common.Constants;
import com.wujie.im.entity.Message;
import com.wujie.im.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;

@Service
@RequiredArgsConstructor
public class DesktopSearchService {
    private final NamedParameterJdbcTemplate db;
    private final ConversationService conversations;
    private final MessageService messages;

    private static final String VISIBLE = """
            (c.type <> 'GROUP' OR EXISTS (SELECT 1 FROM group_member gm WHERE gm.group_id=c.type_id AND gm.user_id=c.user_id AND gm.deleted=0))
            AND (c.type <> 'CHANNEL' OR EXISTS (
                SELECT 1 FROM channel_member cm JOIN channel ch ON ch.id=cm.channel_id AND ch.deleted=0
                WHERE cm.channel_id=c.type_id AND cm.user_id=c.user_id AND cm.deleted=0))
            """;
    private static final String MESSAGE_JOIN = """
            FROM conversation c JOIN conversation source ON source.deleted=0 AND source.type=c.type AND (
                    (c.type='SELF' AND source.id=c.id) OR
                    (c.type IN ('GROUP','CHANNEL') AND source.type_id=c.type_id) OR
                    (c.type='SINGLE' AND ((source.user_id=c.user_id AND source.type_id=c.type_id)
                                      OR (source.user_id=c.type_id AND source.type_id=c.user_id))))
            JOIN message m ON m.conversation_id=source.id AND m.deleted=0
            """;
    private static final String TITLES = """
            LEFT JOIN group_info g ON c.type='GROUP' AND g.id=c.type_id
            LEFT JOIN channel ch ON c.type='CHANNEL' AND ch.id=c.type_id
            LEFT JOIN `user` u ON c.type='SINGLE' AND u.id=c.type_id
            LEFT JOIN user_profile up ON up.user_id=u.id
            """;
    private static final String TITLE = """
            CASE c.type WHEN 'SELF' THEN '传给自己' WHEN 'GROUP' THEN COALESCE(g.name, '群聊')
            WHEN 'CHANNEL' THEN ch.name
            ELSE COALESCE(NULLIF(up.nickname,''),u.username,'联系人') END
            """;
    private static final String SENDER = "COALESCE(NULLIF(sp.nickname,''),su.username,'用户')";
    private static final String SENDERS = """
            LEFT JOIN `user` su ON su.id=m.sender_id
            LEFT JOIN user_profile sp ON sp.user_id=su.id
            """;
    private static final int PAGE = 30;

    public record ResultRow(String id, String conversationId, String messageId, String title, String sender,
                            String kind, String preview, LocalDateTime time, String attachmentId, String url, Long size,
                            String channelId, String stream) {}
    public record Page(List<ResultRow> items, String nextCursor) {}
    public record Context(List<Message> messages, String anchorId, boolean hasOlder, boolean hasNewer) {}

    public Page search(long user, String category, String q, Long conversationId, Long senderId,
                       LocalDateTime from, LocalDateTime until, String kind, String cursor) {
        return search(user, category, q, conversationId, senderId, from, until, kind, cursor, null);
    }

    public Page searchChannel(long user, long conversationId, String keyword, String stream, String cursor) {
        if (keyword == null || keyword.isBlank()) throw BusinessException.badRequest("请输入搜索关键词");
        if (stream != null && !Constants.STREAM_BROADCAST.equals(stream) && !Constants.STREAM_DISCUSSION.equals(stream)) {
            throw BusinessException.badRequest("消息流无效");
        }
        return search(user, "MESSAGE", keyword, conversationId, null, null, null, null, cursor, stream);
    }

    private Page search(long user, String category, String q, Long conversationId, Long senderId,
                        LocalDateTime from, LocalDateTime until, String kind, String cursor, String stream) {
        if (conversationId != null) conversations.requireAccess(user, conversationId);
        String term = Objects.toString(q, "").strip();
        if (term.length() > 160 || (from != null && until != null && from.isAfter(until))) {
            throw BusinessException.badRequest("搜索词或时间范围无效");
        }
        var vars = new HashMap<String, Object>();
        vars.put("user", user);
        vars.put("q", "%" + term.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%");
        long[] key = parseCursor(cursor);
        vars.put("cursor", key[0]);
        vars.put("ordinal", key[1]);
        vars.put("conversation", conversationId);
        vars.put("sender", senderId);
        vars.put("from", from);
        vars.put("until", until);
        vars.put("kind", kind);
        vars.put("stream", stream);
        return switch (category) {
            case "CONVERSATION" -> simplePage(db.query("""
                    SELECT DISTINCT c.id, %s AS title, IF(c.type='CHANNEL',c.type_id,NULL) FROM conversation c %s
                    WHERE c.user_id=:user AND c.deleted=0 AND c.visibility!='DELETED' AND %s AND c.id<:cursor
                    AND (%s) LIKE :q ESCAPE '!' ORDER BY c.id DESC LIMIT 31
                    """.formatted(TITLE, TITLES, VISIBLE, TITLE), vars, (r, i) ->
                    new ResultRow(r.getString(1), r.getString(1), null, r.getString(2), null, "CONVERSATION", null,
                            null, null, null, null, r.getString(3), null)));
            case "CONTACT" -> simplePage(db.query("""
                    SELECT DISTINCT u.id, COALESCE(NULLIF(fr.remark,''),NULLIF(up.nickname,''),u.username) AS title
                    FROM friend_relation fr JOIN `user` u ON u.id=fr.friend_id AND u.deleted=0
                    LEFT JOIN user_profile up ON up.user_id=u.id
                    WHERE fr.user_id=:user AND fr.deleted=0 AND u.id<:cursor
                    AND (u.username LIKE :q ESCAPE '!' OR up.nickname LIKE :q ESCAPE '!' OR fr.remark LIKE :q ESCAPE '!')
                    ORDER BY u.id DESC LIMIT 31
                    """, vars, (r, i) -> new ResultRow(r.getString(1), null, null, r.getString(2),
                    null, "CONTACT", null, null, null, null, null, null, null)));
            case "MESSAGE" -> messagePage(vars, false, conversationId, senderId, from, until, kind, term);
            case "ASSET" -> messagePage(vars, true, conversationId, senderId, from, until, kind, term);
            default -> throw BusinessException.badRequest("未知搜索分类");
        };
    }

    private Page messagePage(Map<String, Object> params, boolean assets, Long conversationId, Long senderId,
                             LocalDateTime from, LocalDateTime until, String kind, String term) {
        String projection = assets ? """
                a.kind, LEFT(a.name,240), a.attachment_id, a.legacy_url, a.size_bytes, a.ordinal
                """ : "m.content_type, LEFT(m.content,240), NULL, NULL, NULL, 0";
        String sql = "SELECT DISTINCT m.id, c.id, " + TITLE + " AS title, " + SENDER + " AS sender, m.create_time, " + projection
                + ", IF(c.type='CHANNEL',c.type_id,NULL), m.stream"
                + " " + MESSAGE_JOIN + TITLES + SENDERS
                + (assets ? " JOIN message_asset a ON a.message_id=m.id " : "")
                + " WHERE c.user_id=:user AND c.deleted=0 AND " + VISIBLE + " AND m.recall=0 AND m.id>c.history_cleared_through "
                + (assets ? " AND (m.id<:cursor OR (m.id=:cursor AND a.ordinal>:ordinal))" : " AND m.id<:cursor")
                + (conversationId != null ? " AND c.id=:conversation" : "")
                + (params.get("stream") != null ? " AND m.stream=:stream" : "")
                + (senderId != null ? " AND m.sender_id=:sender" : "")
                + (from != null ? " AND m.create_time>=:from" : "")
                + (until != null ? " AND m.create_time<=:until" : "")
                + (kind != null && !kind.isBlank() ? (assets ? " AND a.kind=:kind" : " AND m.content_type=:kind") : "")
                + (!term.isBlank() ? (assets ? " AND a.name LIKE :q ESCAPE '!'" : " AND m.content LIKE :q ESCAPE '!'") : "")
                + (assets ? " ORDER BY m.id DESC, a.ordinal ASC LIMIT 31" : " ORDER BY m.id DESC LIMIT 31");
        var rows = db.query(sql, params, (r, i) -> {
            String id = r.getString(1);
            String rowId = assets ? id + ":" + r.getInt(11) : id;
            return new ResultRow(rowId, r.getString(2), id, r.getString(3), r.getString(4),
                    r.getString(6), r.getString(7), r.getObject(5, LocalDateTime.class), r.getString(8),
                    r.getString(9), r.getObject(10, Long.class), r.getString(12), r.getString(13));
        });
        return simplePage(rows);
    }

    @Transactional(readOnly = true)
    public Context context(long user, long conversationId, long anchorId) {
        var target = conversations.requireAccess(user, conversationId);
        var anchor = messages.requireMessageInConversation(target, anchorId);
        if (Objects.equals(anchor.getRecall(), 1)) throw BusinessException.forbidden("消息已撤回");
        String stream = Constants.CONV_CHANNEL.equals(target.getType()) ? anchor.getStream() : null;
        List<Long> before = windowIds(user, conversationId, anchorId, stream, false);
        List<Long> after = windowIds(user, conversationId, anchorId, stream, true);
        var ids = new ArrayList<>(before.subList(0, Math.min(20, before.size())));
        Collections.reverse(ids);
        ids.add(anchorId);
        ids.addAll(after.subList(0, Math.min(20, after.size())));
        return new Context(messages.getMessagesByIds(ids, target.historyCutoff()), Long.toString(anchorId), before.size() > 20, after.size() > 20);
    }

    private List<Long> windowIds(long user, long conversationId, long anchor, String stream, boolean after) {
        var params = new HashMap<String, Object>();
        params.put("conversation", conversationId);
        params.put("user", user);
        params.put("anchor", anchor);
        params.put("stream", stream);
        return db.queryForList("SELECT m.id " + MESSAGE_JOIN + " WHERE c.id=:conversation AND c.user_id=:user AND c.deleted=0 "
                        + "AND m.id>c.history_cleared_through AND "
                        + VISIBLE + (stream != null ? " AND m.stream=:stream AND m.recall=0" : "")
                        + (after ? " AND m.id>:anchor ORDER BY m.id LIMIT 21" : " AND m.id<:anchor ORDER BY m.id DESC LIMIT 21"),
                params, Long.class);
    }

    private static Page simplePage(List<ResultRow> rows) {
        int count = Math.min(PAGE, rows.size());
        return new Page(rows.subList(0, count), rows.size() > PAGE ? rows.get(count - 1).id() : null);
    }

    private static long[] parseCursor(String cursor) {
        if (cursor == null || cursor.isBlank()) return new long[]{Long.MAX_VALUE, 0};
        try {
            String[] parts = cursor.split(":", -1);
            if (parts.length > 2) throw new IllegalArgumentException();
            long id = Long.parseLong(parts[0]);
            long ordinal = parts.length == 2 ? Long.parseLong(parts[1]) : 0;
            if (id < 1 || ordinal < 0 || ordinal > 150) throw new IllegalArgumentException();
            return new long[]{id, ordinal};
        } catch (IllegalArgumentException ex) {
            throw BusinessException.badRequest("分页游标无效");
        }
    }
}
