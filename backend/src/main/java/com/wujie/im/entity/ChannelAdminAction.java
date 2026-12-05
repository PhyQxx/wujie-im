package com.wujie.im.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("channel_admin_action")
public class ChannelAdminAction {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long channelId;
    private Long actorId;
    private String origin;
    private String action;
    private String fromState;
    private String toState;
    private Long fromVersion;
    private Long toVersion;
    private String requestKey;
    private String internalReason;
    private String publicExplanation;
    private LocalDateTime occurredAt;
}
