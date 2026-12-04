package com.wujie.im.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.wujie.im.entity.ChannelMember;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface ChannelMemberMapper extends BaseMapper<ChannelMember> {
    // 退订/移除成员必须物理删除：channel_member 有 (channel_id, user_id) 唯一键，
    // 逻辑删除的占位行会让成员重新加入时唯一键冲突
    @Delete("DELETE FROM channel_member WHERE channel_id = #{channelId} AND user_id = #{userId}")
    int deletePhysically(@Param("channelId") Long channelId, @Param("userId") Long userId);
}
