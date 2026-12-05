package com.wujie.im.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.wujie.im.entity.Channel;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface ChannelMapper extends BaseMapper<Channel> {
    @Select("SELECT * FROM channel WHERE id = #{id} FOR UPDATE")
    Channel lockById(@Param("id") Long id);

    @Update("""
        UPDATE channel SET moderation_state = #{status}, moderation_version = moderation_version + 1,
                           update_time = CURRENT_TIMESTAMP
        WHERE id = #{id} AND deleted = 0
        """)
    void updateModeration(@Param("id") Long id, @Param("status") String status);

    @Update("""
        UPDATE channel SET deleted = 1, invite_code = NULL, moderation_version = moderation_version + 1,
                           update_time = CURRENT_TIMESTAMP
        WHERE id = #{id} AND deleted = 0
        """)
    void dissolve(@Param("id") Long id);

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
}
