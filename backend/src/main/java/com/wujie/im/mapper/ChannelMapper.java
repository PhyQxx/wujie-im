package com.wujie.im.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.wujie.im.entity.Channel;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface ChannelMapper extends BaseMapper<Channel> {
    @Select("""
        <script>
        SELECT c.*, COUNT(m.id) AS member_count FROM channel c
        JOIN channel_member m ON m.channel_id = c.id AND m.deleted = 0
        WHERE c.deleted = 0 AND c.type = 'PUBLIC'
        <if test="keyword != null and keyword != ''">AND c.name LIKE CONCAT('%', #{keyword}, '%')</if>
        GROUP BY c.id ORDER BY member_count DESC, c.id DESC
        </script>
        """)
    java.util.List<Channel> searchPublic(@Param("keyword") String keyword);
}
