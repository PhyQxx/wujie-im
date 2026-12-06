package com.wujie.im.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.wujie.im.dto.ChannelApplication;
import com.wujie.im.entity.ChannelJoinRequest;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;

@Mapper
public interface ChannelJoinRequestMapper extends BaseMapper<ChannelJoinRequest> {
    @Select("SELECT * FROM channel_join_request WHERE id=#{requestId} AND deleted=0 FOR UPDATE")
    ChannelJoinRequest lockById(@Param("requestId") Long requestId);

    // update_time 与其余写入路径（MetaObjectHandler 填充）同源，由应用侧传入，不能用数据库 CURRENT_TIMESTAMP
    @Update("""
        UPDATE channel_join_request SET update_time = IF(status = 'PENDING', #{now}, update_time),
                                        status = IF(status = 'PENDING', 'CANCELLED', status), deleted = 1
        WHERE channel_id = #{channelId} AND deleted = 0
        """)
    void closeForChannel(@Param("channelId") Long channelId, @Param("now") LocalDateTime now);

    @Update("""
        UPDATE channel_join_request SET status='INVITED', update_time=#{now}
        WHERE channel_id=#{channelId} AND user_id=#{userId} AND status='PENDING' AND deleted=0
        """)
    void closeJoinedByInvite(@Param("channelId") Long channelId, @Param("userId") Long userId,
                             @Param("now") LocalDateTime now);

    @Select("""
        SELECT r.id, c.id AS channel_id, c.name AS channel_name, r.status, r.create_time, r.update_time,
               cm.id IS NOT NULL AS joined
        FROM channel_join_request r
        LEFT JOIN channel c ON c.id=r.channel_id AND c.deleted=0
        LEFT JOIN channel_member cm ON cm.channel_id=c.id AND cm.user_id=r.user_id AND cm.deleted=0
        WHERE r.user_id=#{userId} AND r.id < #{beforeId}
        ORDER BY r.id DESC LIMIT 31
        """)
    java.util.List<ChannelApplication> listForApplicant(@Param("userId") Long userId, @Param("beforeId") Long beforeId);
}
