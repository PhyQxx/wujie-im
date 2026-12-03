package com.wujie.im.controller;

import com.wujie.im.common.JwtAuthInterceptor;
import com.wujie.im.common.Result;
import com.wujie.im.entity.Conversation;
import com.wujie.im.service.*;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import com.wujie.im.exception.BusinessException;
import org.springframework.core.io.Resource;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/desktop")
public class DesktopController {
    private final DesktopAttachmentService attachments;
    private final DesktopSearchService search;
    private final ConversationService conversations;
    private final MessageService messages;
    @Value("${wujie.desktop.enabled:false}") private boolean enabled;

    private void requireEnabled() {
        if (!enabled) throw new BusinessException(503, "桌面功能暂未开启");
    }

    @GetMapping("/available")
    public Result<Boolean> available() { return Result.success(enabled); }

    @GetMapping("/search")
    public Result<DesktopSearchService.Page> search(@RequestParam String category, @RequestParam(required=false) String q,
            @RequestParam(required=false) Long conversationId, @RequestParam(required=false) Long senderId,
            @RequestParam(required=false) @DateTimeFormat(iso=DateTimeFormat.ISO.DATE_TIME) LocalDateTime from,
            @RequestParam(required=false) @DateTimeFormat(iso=DateTimeFormat.ISO.DATE_TIME) LocalDateTime until,
            @RequestParam(required=false) String kind, @RequestParam(required=false) String cursor, HttpServletRequest request) {
        requireEnabled();
        return Result.success(search.search(user(request), category, q, conversationId, senderId, from, until, kind, cursor));
    }

    @GetMapping("/context/{conversation}/{message}")
    public Result<DesktopSearchService.Context> context(@PathVariable long conversation, @PathVariable long message, HttpServletRequest request) {
        requireEnabled();
        return Result.success(search.context(user(request), conversation, message));
    }

    @PutMapping("/self")
    public Result<Conversation> self(HttpServletRequest request) {
        requireEnabled();
        Conversation conversation = conversations.getOrCreateSelf(user(request));
        if (conversation.getVisibility() != null && conversation.getVisibility() != Conversation.Visibility.OPEN) {
            conversation = conversations.changeVisibility(user(request), conversation.getId(), Conversation.Visibility.OPEN);
            conversations.notifyVisibilityChanged(conversation);
        }
        return Result.success(conversation);
    }

    @PostMapping("/attachments")
    public Result<DesktopAttachmentService.Upload> upload(@RequestParam long conversationId, @RequestParam String uploadRequestId,
            @RequestParam boolean image, @RequestParam MultipartFile file, HttpServletRequest request) throws IOException {
        requireEnabled();
        return Result.success(attachments.upload(user(request), conversationId, uploadRequestId, image, file));
    }

    @GetMapping("/attachments/{conversation}/{message}/{attachment}")
    public ResponseEntity<Resource> download(@PathVariable long conversation, @PathVariable long message,
            @PathVariable long attachment, @RequestParam(defaultValue="false") boolean preview, HttpServletRequest request) {
        var file = attachments.download(user(request), conversation, message, attachment, messages);
        var disposition = preview && file.type().startsWith("image/") ? ContentDisposition.inline() : ContentDisposition.attachment();
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(file.type())).contentLength(file.size())
                .cacheControl(CacheControl.noStore()).header("X-Content-Type-Options", "nosniff")
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.filename(file.name(), StandardCharsets.UTF_8).build().toString())
                .body(file.resource());
    }

    static long user(HttpServletRequest request) { return (Long) request.getAttribute(JwtAuthInterceptor.ATTR_USER_ID); }
}
