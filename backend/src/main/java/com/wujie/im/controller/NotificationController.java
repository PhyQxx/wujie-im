package com.wujie.im.controller;

import com.wujie.im.common.Result;
import com.wujie.im.service.AdminChannelService;
import com.wujie.im.entity.Notification;
import com.wujie.im.service.NotificationService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/notification")
public class NotificationController {
    @Autowired
    private NotificationService notificationService;

    @GetMapping("/list/{userId}")
    public Result<List<Notification>> getNotifications(@PathVariable Long userId,
                                                       jakarta.servlet.http.HttpServletRequest request) {
        userId = currentUserId(request);
        return Result.success(notificationService.getNotifications(userId));
    }

    @GetMapping("/unread/{userId}")
    public Result<List<Notification>> getUnread(@PathVariable Long userId,
                                                jakarta.servlet.http.HttpServletRequest request) {
        userId = currentUserId(request);
        return Result.success(notificationService.getUnread(userId));
    }

    @PutMapping("/read/{id}")
    public Result<Void> markAsRead(@PathVariable Long id, jakarta.servlet.http.HttpServletRequest request) {
        notificationService.markAsRead(id, currentUserId(request));
        return Result.success();
    }

    @PutMapping("/read/all")
    public Result<Void> markAllAsRead(jakarta.servlet.http.HttpServletRequest request) {
        notificationService.markAllAsRead(currentUserId(request));
        return Result.success();
    }

    @PostMapping("/send")
    public Result<Void> sendNotification(@RequestBody Map<String, Object> params) {
        if (params.get("type") instanceof String type && AdminChannelService.NOTIFICATION_TYPE.equalsIgnoreCase(type.strip())) {
            throw com.wujie.im.exception.BusinessException.forbidden("频道处置通知由系统生成");
        }
        if ("MESSAGE_REMINDER".equals(params.get("type"))) {
            throw com.wujie.im.exception.BusinessException.forbidden("消息提醒由系统生成");
        }
        notificationService.sendNotification(
                Long.valueOf(params.get("userId").toString()),
                (String) params.get("type"),
                (String) params.get("title"),
                (String) params.get("content"),
                params.get("sourceId") != null ? Long.valueOf(params.get("sourceId").toString()) : null
        );
        return Result.success();
    }
    private Long currentUserId(jakarta.servlet.http.HttpServletRequest request) {
        return (Long) request.getAttribute(com.wujie.im.common.JwtAuthInterceptor.ATTR_USER_ID);
    }
}
