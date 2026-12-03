package com.wujie.im.controller;

import com.wujie.im.common.Result;
import com.wujie.im.service.DesktopSummaryService;
import com.wujie.im.service.DesktopWorkflowService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/desktop")
@ConditionalOnProperty(name="wujie.desktop.enabled", havingValue="true")
public class DesktopWorkflowController {
    private final DesktopWorkflowService service;
    private final DesktopSummaryService summaries;

    public record Forward(long sourceConversationId, long targetConversationId, List<Long> messageIds, String mode, String requestId) {}
    public record ReminderInput(long conversationId, long messageId, Instant dueAt, String requestId) {}
    public record ReminderChange(int version, String action, Instant dueAt) {}
    public record MentionChange(List<Long> messageIds, boolean handled) {}
    public record SummaryInput(int hours, int limit, long anchor) {}
    public record SummarySetting(boolean enabled) {}

    @PostMapping("/forward")
    public Result<List<String>> forward(@RequestBody Forward body, HttpServletRequest request) {
        return Result.success(service.forward(DesktopController.user(request), body.sourceConversationId(), body.targetConversationId(),
                body.messageIds(), body.mode(), body.requestId()));
    }

    @PostMapping("/reminders")
    public Result<DesktopWorkflowService.Reminder> createReminder(@RequestBody ReminderInput body, HttpServletRequest request) {
        return Result.success(service.createReminder(DesktopController.user(request), body.conversationId(), body.messageId(), body.dueAt(), body.requestId()));
    }

    @GetMapping("/reminders")
    public Result<List<DesktopWorkflowService.Reminder>> reminders(@RequestParam(required=false) Long before, HttpServletRequest request) {
        return Result.success(service.reminders(DesktopController.user(request), before));
    }

    @GetMapping("/reminders/{id}")
    public Result<DesktopWorkflowService.Reminder> reminder(@PathVariable long id, HttpServletRequest request) {
        return Result.success(service.reminder(DesktopController.user(request), id));
    }

    @PatchMapping("/reminders/{id}")
    public Result<Void> updateReminder(@PathVariable long id, @RequestBody ReminderChange body, HttpServletRequest request) {
        service.updateReminder(DesktopController.user(request), id, body.version(), body.action(), body.dueAt());
        return Result.success();
    }

    @GetMapping("/mentions")
    public Result<List<DesktopWorkflowService.Mention>> mentions(@RequestParam(required=false) Boolean handled,
            @RequestParam(required=false) Long groupId, @RequestParam(required=false) Long before, HttpServletRequest request) {
        return Result.success(service.mentions(DesktopController.user(request), handled, groupId, before));
    }

    @PatchMapping("/mentions")
    public Result<Void> handleMentions(@RequestBody MentionChange body, HttpServletRequest request) {
        service.handleMentions(DesktopController.user(request), body.messageIds(), body.handled());
        return Result.success();
    }

    @GetMapping("/summary/{id}")
    public Result<DesktopSummaryService.Preview> preview(@PathVariable long id, @RequestParam(defaultValue="24") int hours,
            @RequestParam(defaultValue="100") int limit, HttpServletRequest request) {
        return Result.success(summaries.preview(DesktopController.user(request), id, hours, limit));
    }

    @PutMapping("/summary/{id}")
    public Result<Void> settings(@PathVariable long id, @RequestBody SummarySetting body, HttpServletRequest request) {
        summaries.setEnabled(DesktopController.user(request), id, body.enabled());
        return Result.success();
    }

    @PostMapping("/summary/{id}")
    public Result<DesktopSummaryService.Summary> summary(@PathVariable long id, @RequestBody SummaryInput body, HttpServletRequest request) {
        return Result.success(summaries.summarize(DesktopController.user(request), id, body.hours(), body.limit(), body.anchor(),
                request.getHeader("Idempotency-Key")));
    }
}
