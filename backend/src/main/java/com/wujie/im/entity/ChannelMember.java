package com.wujie.im.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.time.LocalDateTime;

@Data
@TableName("channel_member")
public class ChannelMember {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long channelId;
    private Long userId;
    private String role; // OWNER/ADMIN/MEMBER
    private LocalDateTime joinTime;
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;
    @TableLogic
    private Integer deleted;
    @TableField(exist = false)
    private String username;
    @TableField(exist = false)
    private String nickname;
    @TableField(exist = false)
    private String avatar;
    @TableField(exist = false)
    private String userRole; // user 表角色，机器人成员为 ROBOT
}
