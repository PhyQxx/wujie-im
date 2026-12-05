package com.wujie.im.entity;

import com.baomidou.mybatisplus.annotation.*;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Data;
import java.time.LocalDateTime;

@Data
@TableName("channel")
public class Channel {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String name;
    private String description;
    private String avatar;
    private String type; // PUBLIC/PRIVATE
    private String category;
    @JsonIgnore
    private Long pinnedMessageId;
    private Integer needAudit;
    private Long ownerId;
    private String announcement;
    private String inviteCode;
    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;
    @TableLogic
    private Integer deleted;
    @JsonIgnore
    private String moderationState;
    @JsonIgnore
    private Long moderationVersion;

    public String effectiveStatus() {
        if (Integer.valueOf(1).equals(deleted)) return "DISSOLVED";
        return "SUSPENDED".equals(moderationState) ? "SUSPENDED" : "ACTIVE";
    }

    public long version() {
        return moderationVersion == null ? 0L : moderationVersion;
    }
    @TableField(exist = false)
    private Integer memberCount;
}
