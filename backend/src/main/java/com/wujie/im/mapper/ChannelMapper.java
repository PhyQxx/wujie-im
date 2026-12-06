package com.wujie.im.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.wujie.im.dto.ChannelDirectoryItem;
import com.wujie.im.entity.Channel;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;

@Mapper
public interface ChannelMapper extends BaseMapper<Channel> {
    @Select("SELECT * FROM channel WHERE id = #{id} FOR UPDATE")
    Channel lockById(@Param("id") Long id);

    // update_time 与应用填充（MetaObjectHandler）同源，由调用方传入，不能用数据库 CURRENT_TIMESTAMP
    @Update("""
        UPDATE channel SET moderation_state = #{status}, moderation_version = moderation_version + 1,
                           update_time = #{now}
        WHERE id = #{id} AND deleted = 0
        """)
    void updateModeration(@Param("id") Long id, @Param("status") String status, @Param("now") LocalDateTime now);

    @Update("""
        UPDATE channel SET deleted = 1, invite_code = NULL, moderation_version = moderation_version + 1,
                           update_time = #{now}
        WHERE id = #{id} AND deleted = 0
        """)
    void dissolve(@Param("id") Long id, @Param("now") LocalDateTime now);

    @Select("""
        <script>
        SELECT c.*, COUNT(m.id) AS member_count FROM channel c
        JOIN channel_member m ON m.channel_id = c.id AND m.deleted = 0
        WHERE c.deleted = 0 AND c.type = 'PUBLIC' AND c.moderation_state = 'ACTIVE'
        <if test="keyword != null and keyword != ''">AND c.name LIKE CONCAT('%', #{keyword}, '%')</if>
        GROUP BY c.id ORDER BY member_count DESC, c.id DESC
        </script>
        """)
    java.util.List<Channel> searchPublic(@Param("keyword") String keyword);

    @Select("""
        <script>
        SELECT c.id, c.name, c.description, c.avatar, c.category, c.need_audit,
               COUNT(m.id) AS member_count, MAX(m.user_id = #{viewer}) AS joined,
               EXISTS (SELECT 1 FROM channel_join_request r WHERE r.channel_id=c.id AND r.user_id=#{viewer}
                       AND r.deleted=0 AND r.status='PENDING') AS pending
        FROM channel c JOIN channel_member m ON m.channel_id = c.id AND m.deleted = 0
        WHERE c.deleted = 0 AND c.type = 'PUBLIC' AND c.moderation_state = 'ACTIVE'
        <if test="category != null">AND c.category = #{category}</if>
        <if test="term != null">
            AND (c.name LIKE #{term} ESCAPE '!' OR c.description LIKE #{term} ESCAPE '!')
        </if>
        GROUP BY c.id
        <if test="beforeId != null">
            HAVING member_count &lt; #{beforeCount} OR (member_count = #{beforeCount} AND c.id &lt; #{beforeId})
        </if>
        ORDER BY member_count DESC, c.id DESC
        LIMIT 31
        </script>
        """)
    java.util.List<ChannelDirectoryItem> directory(@Param("viewer") long viewer, @Param("term") String term,
            @Param("category") String category, @Param("beforeCount") Integer beforeCount, @Param("beforeId") Long beforeId);

    @Update("UPDATE channel SET pinned_message_id = #{messageId} WHERE id = #{channelId} AND deleted = 0")
    void updatePinnedMessage(@Param("channelId") Long channelId, @Param("messageId") Long messageId);

    @Insert("""
        INSERT INTO channel_membership_event (channel_id, action, occurred_at)
        SELECT #{channelId}, #{action}, UTC_TIMESTAMP(6) FROM `user`
        WHERE id=#{userId} AND deleted=0 AND COALESCE(role,'')<>'ROBOT'
        """)
    int recordMembership(@Param("channelId") long channelId, @Param("userId") long userId, @Param("action") String action);
}
