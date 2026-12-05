package com.wujie.im.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("channel_invite")
public class ChannelInvite {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long channelId;
    private String code;
    private String note;
    private Long createdBy;
    private LocalDateTime createdAt;
    private LocalDateTime expiresAt;
    private Integer maxUses;
    private long usedCount;
    private LocalDateTime revokedAt;
}
