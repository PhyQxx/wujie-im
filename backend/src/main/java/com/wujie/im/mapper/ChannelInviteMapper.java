package com.wujie.im.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.wujie.im.entity.ChannelInvite;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface ChannelInviteMapper extends BaseMapper<ChannelInvite> {
    @Select("SELECT * FROM channel_invite WHERE id=#{id} FOR UPDATE")
    ChannelInvite lockById(long id);
}
