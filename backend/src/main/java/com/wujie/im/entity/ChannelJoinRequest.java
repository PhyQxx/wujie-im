package com.wujie.im.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.time.LocalDateTime;

@Data
@TableName("channel_join_request")
public class ChannelJoinRequest {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long channelId;
    private Long userId;
    private String reason;
    private String status; // PENDING/AGREED/REJECTED
    private Long reviewerId;
    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;
    @TableLogic
    private Integer deleted;
    @TableField(exist = false)
    private String username;
    @TableField(exist = false)
    private String nickname;
    @TableField(exist = false)
    private String channelName;
}
