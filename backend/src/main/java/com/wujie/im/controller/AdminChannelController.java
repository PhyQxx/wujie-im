package com.wujie.im.controller;

import com.wujie.im.common.JwtAuthInterceptor;
import com.wujie.im.common.Result;
import com.wujie.im.service.AdminChannelService;
import com.wujie.im.service.ChannelReportService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminChannelController {
    private final AdminChannelService service;
    private final ChannelReportService reports;

    @ModelAttribute
    void disableCaching(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
    }

    @ExceptionHandler({MethodArgumentTypeMismatchException.class, HttpMessageNotReadableException.class})
    Result<java.util.Map<String, String>> invalidParameters(HttpServletResponse response) {
        disableCaching(response);
        return new Result<>(400, "频道管理请求参数无效", java.util.Map.of("reason", "INVALID_CHANNEL_ACTION"));
    }

    @GetMapping("/channels")
    public Result<AdminChannelService.Page<AdminChannelService.ChannelRow>> channels(
            @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String id, @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String type, @RequestParam(required = false) String status,
            @RequestParam(required = false) Integer needAudit) {
        return Result.success(service.list(page, size, id, keyword, type, status, needAudit));
    }

    @GetMapping("/channels/{id}")
    public Result<AdminChannelService.ChannelRow> detail(@PathVariable String id, HttpServletResponse response) {
        var detail = service.detail(id);
        response.setHeader(AdminChannelService.VERSION_HEADER, Long.toString(detail.version()));
        return Result.success(detail.item());
    }

    @PostMapping("/channels/{id}/actions")
    public Result<AdminChannelService.Receipt> apply(@PathVariable String id,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @RequestBody AdminChannelService.ActionInput input, HttpServletRequest request) {
        long actor = (Long) request.getAttribute(JwtAuthInterceptor.ATTR_USER_ID);
        return Result.success(service.apply(id, actor, key, input));
    }

    @GetMapping("/channel-actions")
    public Result<AdminChannelService.Page<AdminChannelService.AuditRow>> audit(
            @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String channelId, @RequestParam(required = false) String action,
            @RequestParam(required = false) String origin) {
        return Result.success(service.audit(page, size, channelId, action, origin));
    }

    @GetMapping("/channel-reports")
    public Result<ChannelReportService.Page> reports(@RequestParam(required = false) String status,
            @RequestParam(required = false) Long beforeId) {
        return Result.success(reports.reviewQueue(status, beforeId));
    }

    @PutMapping("/channel-reports/{id}")
    public Result<Void> resolveReport(@PathVariable Long id, @RequestBody ChannelReportService.Decision decision,
            HttpServletRequest request) {
        reports.resolve(id, (Long) request.getAttribute(JwtAuthInterceptor.ATTR_USER_ID), decision);
        return Result.success();
    }
}
