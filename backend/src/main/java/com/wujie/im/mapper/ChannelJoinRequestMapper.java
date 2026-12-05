package com.wujie.im.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.wujie.im.entity.ChannelJoinRequest;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface ChannelJoinRequestMapper extends BaseMapper<ChannelJoinRequest> {
    @Update("""
        UPDATE channel_join_request SET status = IF(status = 'PENDING', 'CANCELLED', status),
                                        deleted = 1, update_time = CURRENT_TIMESTAMP
        WHERE channel_id = #{channelId} AND deleted = 0
        """)
    void closeForChannel(@Param("channelId") Long channelId);
}
