package com.wujie.im.controller;

import com.wujie.im.common.Result;
import com.wujie.im.entity.Message;
import com.wujie.im.service.MessageService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/message")
public class MessageController {
    @Autowired
    private MessageService messageService;
    @Autowired
    private com.wujie.im.mapper.MessageMapper messageMapper;
    @Autowired
    private com.wujie.im.service.ConversationService conversationService;
    @Autowired
    private com.wujie.im.service.ReactionService reactionService;

    @PutMapping("/{id}/edit")
    public Result<Message> editMessage(@PathVariable Long id, @RequestBody Map<String, Object> params,
                                       jakarta.servlet.http.HttpServletRequest request) {
        String content = params.get("content") == null ? null : params.get("content").toString();
        return Result.success(messageService.editBroadcastMessage(currentUserId(request), id, content));
    }

    @PostMapping("/{id}/reaction")
    public Result<Map<String, Object>> toggleReaction(@PathVariable Long id,
                                                      @RequestBody Map<String, Object> params,
                                                      jakarta.servlet.http.HttpServletRequest request) {
        String emoji = params.get("emoji") == null ? null : params.get("emoji").toString();
        return Result.success(reactionService.toggleReaction(currentUserId(request), id, emoji));
    }

    @GetMapping("/{id}/reactions")
    public Result<Map<String, Object>> getReactions(@PathVariable Long id, jakarta.servlet.http.HttpServletRequest request) {
        return Result.success(reactionService.reactionsOf(currentUserId(request), id));
    }

    @PostMapping("/send")
    public Result<Message> sendMessage(@RequestBody Map<String, Object> params,
                                       jakarta.servlet.http.HttpServletRequest request) {
        if (params.get("conversationId") == null || params.get("content") == null && params.get("stickerItemId") == null) {
            return Result.error("参数错误");
        }
        conversationService.requireAccess(currentUserId(request), Long.valueOf(params.get("conversationId").toString()));
        String meta = params.get("meta") != null ? (String) params.get("meta") : null;
        Long replyId = params.get("replyId") != null ? Long.valueOf(params.get("replyId").toString()) : null;
        List<Long> attachmentIds = List.of();
        if (params.containsKey("attachmentIds")) {
            if (!(params.get("attachmentIds") instanceof List<?> list) || list.size() > 10) return Result.error(400, "附件列表无效");
            try { attachmentIds = list.stream().map(id -> Long.valueOf(String.valueOf(id))).toList(); }
            catch (NumberFormatException ex) { return Result.error(400, "附件列表无效"); }
        }
        // 发送者身份以 token 为准，body 中的 senderId 仅作兼容忽略
        Long stickerItemId = params.get("stickerItemId") == null ? null : Long.valueOf(params.get("stickerItemId").toString());
        String stream = params.get("stream") == null ? null : params.get("stream").toString();
        Long topicId = params.get("broadcastTopicId") == null ? null : Long.valueOf(params.get("broadcastTopicId").toString());
        return Result.success(messageService.sendTopicMessage(currentUserId(request),
                Long.valueOf(params.get("conversationId").toString()), (String) params.get("content"),
                (String) params.get("contentType"), meta, replyId, attachmentIds, stickerItemId, stream, topicId));
    }

    @GetMapping("/list/{conversationId}")
    public Result<List<Message>> getMessages(@PathVariable Long conversationId,
                                            @RequestParam(required = false) Long beforeId,
                                            @RequestParam(required = false) String stream,
                                            @RequestParam(defaultValue = "50") int limit, jakarta.servlet.http.HttpServletRequest request) {
        var conversation = conversationService.requireAccess(currentUserId(request), conversationId);
        limit = Math.max(1, Math.min(limit, 100));
        if ((stream == null || stream.isBlank()) && "CHANNEL".equals(conversation.getType())) stream = "BROADCAST";
        return Result.success(messageService.getVisibleHistory(conversation, List.of(conversationId), beforeId, limit, stream));
    }

    @GetMapping("/search")
    public Result<List<Message>> searchMessages(@RequestParam Long conversationId, @RequestParam String keyword, jakarta.servlet.http.HttpServletRequest request) {
        conversationService.requireAccess(currentUserId(request), conversationId);
        return Result.success(messageService.searchMessages(conversationId, keyword));
    }

    @GetMapping("/search-all")
    public Result<List<Message>> searchAll(
            @RequestParam(defaultValue = "") String keyword,
            @RequestParam(required = false) Long senderId,
            @RequestParam(required = false) String contentType,
            @RequestParam(required = false) @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE_TIME) java.time.LocalDateTime from,
            @RequestParam(required = false) @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE_TIME) java.time.LocalDateTime until,
            @RequestParam(required = false) Long beforeId,
            jakarta.servlet.http.HttpServletRequest request) {
        return Result.success(messageMapper.searchAccessible(currentUserId(request), keyword, senderId, contentType, from, until, beforeId));
    }

    @GetMapping("/read-receipts/{conversationId}")
    public Result<List<com.wujie.im.dto.ReadWatermark>> readReceipts(@PathVariable Long conversationId,
                                                                     jakarta.servlet.http.HttpServletRequest request) {
        return Result.success(messageService.getGroupReadWatermarks(currentUserId(request), conversationId));
    }

    @PutMapping("/read")
    public Result<Void> markAsRead(@RequestBody Map<String, Object> params,
                                    jakarta.servlet.http.HttpServletRequest request) {
        Long conversationId = Long.valueOf(params.get("conversationId").toString());
        Long messageId = Long.valueOf(params.get("messageId").toString());
        String stream = params.get("stream") == null ? null : params.get("stream").toString();
        conversationService.requireAccess(currentUserId(request), conversationId);
        messageService.markAsRead(currentUserId(request), conversationId, messageId, stream);
        return Result.success();
    }

    @PutMapping("/recall/{messageId}")
    public Result<Void> recallMessage(@PathVariable Long messageId, @RequestParam Long userId,
                                      jakarta.servlet.http.HttpServletRequest request) {
        messageService.recallMessage(currentUserId(request), messageId);
        return Result.success();
    }
    private Long currentUserId(jakarta.servlet.http.HttpServletRequest request) {
        return (Long) request.getAttribute(com.wujie.im.common.JwtAuthInterceptor.ATTR_USER_ID);
    }
}
