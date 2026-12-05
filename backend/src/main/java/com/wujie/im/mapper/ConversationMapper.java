package com.wujie.im.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.wujie.im.entity.Conversation;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;

@Mapper
public interface ConversationMapper extends BaseMapper<Conversation> {
    @Update("""
        UPDATE conversation SET visibility = 'DELETED', unread_count = 0, last_message_id = NULL,
                                last_message_content = NULL, last_message_time = NULL
        WHERE type = 'CHANNEL' AND type_id = #{channelId} AND deleted = 0
        """)
    void hideChannelConversations(@Param("channelId") Long channelId);

    @Update("""
        UPDATE conversation
        SET visibility = IF(visibility = 'DELETED', 'OPEN', visibility),
            last_message_content = IF(COALESCE(last_message_id, 0) < #{messageId}, #{preview}, last_message_content),
            last_message_time = IF(COALESCE(last_message_id, 0) < #{messageId}, #{time}, last_message_time),
            last_message_id = GREATEST(COALESCE(last_message_id, 0), #{messageId}),
            unread_count = COALESCE(unread_count, 0) + 1
        WHERE id = #{conversationId} AND deleted = 0 AND history_cleared_through < #{messageId}
        """)
    int recordIncomingMessage(@Param("conversationId") long conversationId, @Param("messageId") long messageId,
                              @Param("preview") String preview, @Param("time") LocalDateTime time);
}
