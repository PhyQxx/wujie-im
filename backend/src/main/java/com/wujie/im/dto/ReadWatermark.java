package com.wujie.im.dto;

import lombok.Data;

@Data
public class ReadWatermark {
    private Long userId;
    private String nickname;
    private String avatar;
    private Long lastReadId;
}
