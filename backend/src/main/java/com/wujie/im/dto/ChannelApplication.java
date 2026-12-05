package com.wujie.im.dto;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class ChannelApplication {
    private Long id;
    private Long channelId;
    private String channelName;
    private String status;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
    private boolean joined;
}
