package com.wujie.im.dto;

import lombok.Data;

@Data
public class ChannelSummary {
    private Long id;
    private String name;
    private String description;
    private String avatar;
    private String type;
    private String category;
    private Long pinnedMessageId;
    private boolean pinned;
    private boolean muted;
    private Integer needAudit;
    private String announcement;
    private Long ownerId;
    private String inviteCode;
    private Long conversationId;
    private String role;
    private Integer memberCount;
    private Integer unreadCount;
    private Integer discussionUnread;
    private String status;
    private String moderationVersion;
}
