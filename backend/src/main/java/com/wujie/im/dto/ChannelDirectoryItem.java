package com.wujie.im.dto;

import lombok.Data;

@Data
public class ChannelDirectoryItem {
    private Long id;
    private String name;
    private String description;
    private String avatar;
    private String category;
    private Integer needAudit;
    private Integer memberCount;
    private Boolean joined;
    private Boolean pending;
}
