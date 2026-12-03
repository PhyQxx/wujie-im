package com.wujie.im.controller;

import com.wujie.im.common.Result;
import com.wujie.im.exception.BusinessException;
import com.wujie.im.service.growth.*;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Map;

@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class GrowthAdminController {
    private final GrowthSettings settings;
    private final SignupReferrals referrals;
    private final RewardPolicyService policies;
    private final CreditLedger ledger;
    private final GrowthOutbox outbox;
    private final AiCreditRequests ai;

    public record Adjustment(String requestId, long delta, String reason) {}
    public record Reconcile(Boolean sent, String reason) {}
    public record UpdatePolicy(String expectedVersion, Map<String, Integer> values, String reason) {}

    @GetMapping("/registrations")
    public Result<Map<String, Object>> registrations(@RequestParam(required=false) Long userId, @RequestParam(required=false) Long inviterUserId,
            @RequestParam(required=false) String method, @RequestParam(required=false) String source,
            @RequestParam(required=false) String rewardStatus, @RequestParam(required=false) String keyword,
            @RequestParam(required=false) LocalDate from, @RequestParam(required=false) LocalDate until,
            @RequestParam(required=false) Long cursor, @RequestParam(required=false) Integer limit) {
        settings.requireEnabled();
        return Result.success(referrals.adminList(userId, inviterUserId, method, source, rewardStatus, keyword,
                start(from), start(until), cursor, limit));
    }

    @GetMapping("/registrations/{userId}")
    public Result<Map<String, Object>> detail(@PathVariable long userId) {
        settings.requireEnabled();
        return Result.success(referrals.adminDetail(userId));
    }

    @GetMapping("/ai-credits/users/{userId}")
    public Result<Map<String, Object>> credits(@PathVariable long userId, @RequestParam(required=false) CreditLedger.Type type,
            @RequestParam(required=false) LocalDate from, @RequestParam(required=false) LocalDate until,
            @RequestParam(required=false) Long cursor, @RequestParam(required=false) Integer limit) {
        settings.requireEnabled();
        referrals.adminDetail(userId);
        return Result.success(Map.of("balance", Long.toString(ledger.balance(userId)),
                "ledger", ledger.page(userId, type, cursor, limit, start(from), start(until))));
    }

    @PostMapping("/ai-credits/users/{userId}/adjustments")
    public Result<Map<String, Object>> adjust(@RequestAttribute Long userId, @PathVariable("userId") long target,
                                            @RequestBody Adjustment body) {
        return Result.success(ledger.adjust(userId, target, body.requestId(), body.delta(), body.reason()));
    }

    @GetMapping("/reward-policies")
    public Result<Map<String, Object>> policies(@RequestParam(required=false) Long cursor) {
        settings.requireEnabled();
        return Result.success(policies.view(cursor));
    }

    @PutMapping("/reward-policies/{scope}")
    public Result<RewardPolicyService.Policy> save(@RequestAttribute Long userId, @PathVariable RewardPolicyService.Scope scope,
                                                    @RequestBody UpdatePolicy body) {
        return Result.success(policies.save(userId, scope, body.expectedVersion(), body.values(), body.reason()));
    }

    @GetMapping("/growth/recovery")
    public Result<Map<String, Object>> recovery() {
        settings.requireEnabled();
        return Result.success(Map.of("unknownRequests", ai.unknown(), "failedEvents", outbox.failed()));
    }

    @PostMapping("/growth/ai-requests/{id}/reconcile")
    public Result<Void> reconcile(@RequestAttribute Long userId, @PathVariable long id, @RequestBody Reconcile body) {
        settings.requireEnabled();
        if (body.sent() == null) throw BusinessException.badRequest("请选择确认结果");
        ai.resolveUnknown(userId, id, body.sent(), body.reason());
        return Result.success();
    }

    @PostMapping("/growth/events/{id}/retry")
    public Result<Void> retry(@PathVariable long id) {
        settings.requireEnabled();
        if (!outbox.retry(id)) throw BusinessException.notFound("没有可重试的事件");
        return Result.success();
    }

    private LocalDateTime start(LocalDate date) { return date == null ? null : GrowthSettings.utcStart(date); }
}
