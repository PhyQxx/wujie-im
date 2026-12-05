package com.wujie.im.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.time.LocalDateTime;

@Data
@TableName("message")
public class Message {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long conversationId;
    private Long senderId;
    private String content;
    private String contentType;
    private String meta;
    private String status;
    private Integer recall;
    private Long replyId;
    private Long broadcastTopicId;
    private String stream; // DEFAULT/BROADCAST/DISCUSSION
    private Integer edited;
    private LocalDateTime editedAt;
    @TableField(exist = false)
    private String senderName;
    @TableField(exist = false)
    private String replyContent;
    @TableField(exist = false)
    private java.util.List<java.util.Map<String, Object>> reactions;
    @TableField(exist = false)
    private Integer readCount;
    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;
    @TableLogic
    private Integer deleted;
}
