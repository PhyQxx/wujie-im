package com.wujie.im.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.wujie.im.entity.Message;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface MessageMapper extends BaseMapper<Message> {
    @org.apache.ibatis.annotations.Select("""
        <script>
        SELECT DISTINCT m.id, target.id AS conversation_id, m.sender_id, m.content,
               m.content_type, m.meta, m.status, m.recall, m.reply_id, m.create_time, m.update_time, m.deleted
        FROM message m JOIN conversation source ON source.id = m.conversation_id
        JOIN conversation target ON target.user_id = #{userId} AND target.deleted = 0 AND target.type = source.type
        AND ((target.type = 'SELF' AND source.id = target.id)
          OR (target.type = 'GROUP' AND source.type_id = target.type_id)
          OR (target.type = 'SINGLE' AND ((source.user_id = target.user_id AND source.type_id = target.type_id)
          OR (source.user_id = target.type_id AND source.type_id = target.user_id))))
        WHERE m.deleted = 0 AND m.recall = 0 AND m.id &gt; target.history_cleared_through
        AND (target.type != 'GROUP' OR EXISTS (SELECT 1 FROM group_member gm WHERE gm.group_id = target.type_id AND gm.user_id = #{userId} AND gm.deleted = 0))
        <if test="keyword != null and keyword != ''">AND m.content LIKE CONCAT('%', #{keyword}, '%')</if>
        <if test="senderId != null">AND m.sender_id = #{senderId}</if>
        <if test="contentType != null and contentType != ''">AND m.content_type = #{contentType}</if>
        <if test="from != null">AND m.create_time &gt;= #{from}</if>
        <if test="until != null">AND m.create_time &lt;= #{until}</if>
        <if test="beforeId != null">AND m.id &lt; #{beforeId}</if>
        ORDER BY m.id DESC LIMIT 50
        </script>
        """)
    java.util.List<Message> searchAccessible(@org.apache.ibatis.annotations.Param("userId") Long userId,
        @org.apache.ibatis.annotations.Param("keyword") String keyword,
        @org.apache.ibatis.annotations.Param("senderId") Long senderId,
        @org.apache.ibatis.annotations.Param("contentType") String contentType,
        @org.apache.ibatis.annotations.Param("from") java.time.LocalDateTime from,
        @org.apache.ibatis.annotations.Param("until") java.time.LocalDateTime until,
        @org.apache.ibatis.annotations.Param("beforeId") Long beforeId);

    @org.apache.ibatis.annotations.Select("SELECT COUNT(*) FROM message m " +
            "JOIN conversation source ON source.id = m.conversation_id " +
            "JOIN conversation target ON target.id = #{conversationId} " +
            "WHERE m.deleted = 0 AND m.recall = 0 AND m.sender_id != target.user_id " +
            "AND m.id > target.history_cleared_through " +
            "AND m.id > COALESCE((SELECT MAX(r.last_read_id) FROM message_read r " +
            "WHERE r.user_id = target.user_id AND r.conversation_id = target.id), 0) " +
            "AND source.type = target.type AND ((target.type = 'GROUP' AND source.type_id = target.type_id) " +
            "OR (target.type = 'SINGLE' AND ((source.user_id = target.user_id AND source.type_id = target.type_id) " +
            "OR (source.user_id = target.type_id AND source.type_id = target.user_id))))")
    int countUnread(@org.apache.ibatis.annotations.Param("conversationId") Long conversationId);

    @org.apache.ibatis.annotations.Select("SELECT MIN(m.id) FROM message m " +
            "JOIN conversation source ON source.id = m.conversation_id " +
            "JOIN conversation target ON target.id = #{conversationId} " +
            "WHERE m.deleted = 0 AND m.recall = 0 AND m.sender_id != target.user_id " +
            "AND m.id > target.history_cleared_through " +
            "AND m.id > COALESCE((SELECT MAX(r.last_read_id) FROM message_read r " +
            "WHERE r.user_id = target.user_id AND r.conversation_id = target.id), 0) " +
            "AND source.type = target.type AND ((target.type = 'GROUP' AND source.type_id = target.type_id) " +
            "OR (target.type = 'SINGLE' AND ((source.user_id = target.user_id AND source.type_id = target.type_id) " +
            "OR (source.user_id = target.type_id AND source.type_id = target.user_id))))")
    Long firstUnreadId(@org.apache.ibatis.annotations.Param("conversationId") Long conversationId);

    @org.apache.ibatis.annotations.Select("SELECT * FROM message WHERE conversation_id = #{conversationId} " +
            "AND sender_id = #{senderId} AND deleted = 0 " +
            "AND JSON_UNQUOTE(JSON_EXTRACT(CASE WHEN JSON_VALID(meta) THEN meta ELSE '{}' END, '$.clientMsgId')) = #{clientMsgId} " +
            "ORDER BY id LIMIT 1 FOR UPDATE")
    Message findClientMessage(@org.apache.ibatis.annotations.Param("conversationId") Long conversationId,
                             @org.apache.ibatis.annotations.Param("senderId") Long senderId,
                             @org.apache.ibatis.annotations.Param("clientMsgId") String clientMsgId);

    @org.apache.ibatis.annotations.Select("""
        SELECT gm.user_id AS userId,
               COALESCE(NULLIF(up.nickname,''), u.username, '用户') AS nickname,
               up.avatar AS avatar,
               COALESCE(w.last_read_id, 0) AS lastReadId
        FROM group_member gm
        JOIN `user` u ON u.id = gm.user_id AND u.deleted = 0
        LEFT JOIN user_profile up ON up.id = (SELECT MIN(p.id) FROM user_profile p WHERE p.user_id = u.id)
        LEFT JOIN (
            SELECT mr.user_id, MAX(mr.last_read_id) AS last_read_id
            FROM message_read mr
            JOIN conversation cc ON cc.id = mr.conversation_id AND cc.deleted = 0
            WHERE cc.type = 'GROUP' AND cc.type_id = #{groupId}
            GROUP BY mr.user_id
        ) w ON w.user_id = gm.user_id
        WHERE gm.group_id = #{groupId} AND gm.deleted = 0
          AND COALESCE(u.role,'') <> 'ROBOT'
        """)
    java.util.List<com.wujie.im.dto.ReadWatermark> selectGroupReadWatermarks(@org.apache.ibatis.annotations.Param("groupId") Long groupId);
}
