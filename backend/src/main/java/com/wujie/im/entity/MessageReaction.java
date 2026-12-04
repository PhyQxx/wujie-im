package com.wujie.im.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.time.LocalDateTime;

@Data
@TableName("message_reaction")
public class MessageReaction {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long messageId;
    private Long userId;
    private String emoji;
    private LocalDateTime createTime;
    @TableLogic
    private Integer deleted;
}
