package com.wujie.im.controller;

import com.wujie.im.common.RateLimit;
import com.wujie.im.common.Result;
import com.wujie.im.service.growth.*;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.Map;

@RestController
@RequiredArgsConstructor
public class GrowthController {
    private final GrowthSettings settings;
    private final SignupReferrals referrals;
    private final InviteVerification verification;
    private final CreditLedger ledger;
    private final RewardTasks tasks;

    public record Rotate(String requestId) {}
    public record SendCode(InviteVerification.Channel channel, String target) {}
    public record VerifyCode(String challengeId, String code) {}
    public record SignDate(LocalDate signDate) {}
    public record Claim(LocalDate periodStart) {}

    @GetMapping("/api/auth/growth/available")
    public Result<Boolean> available() { return Result.success(settings.enabled()); }

    @RateLimit(permits = 60)
    @GetMapping("/api/auth/invitations/preview")
    public Result<Map<String, Object>> preview(@RequestParam String code) { return Result.success(referrals.preview(code)); }

    @GetMapping("/api/invitations/me")
    public Result<Map<String, Object>> invitation(@RequestAttribute Long userId) {
        settings.requireEnabled();
        return Result.success(referrals.overview(userId, verification.channels()));
    }

    @PostMapping("/api/invitations/me/rotate")
    public Result<Map<String, Object>> rotate(@RequestAttribute Long userId, @RequestBody Rotate body) {
        settings.requireEnabled();
        return Result.success(referrals.rotate(userId, body.requestId()));
    }

    @RateLimit(permits = 20)
    @PostMapping("/api/invitations/me/verification/send")
    public Result<Map<String, Object>> send(@RequestAttribute Long userId, @RequestBody SendCode body) {
        settings.requireEnabled();
        return Result.success(verification.send(userId, body.channel(), body.target()));
    }

    @RateLimit(permits = 60)
    @PostMapping("/api/invitations/me/verification/confirm")
    public Result<Map<String, Object>> verify(@RequestAttribute Long userId, @RequestBody VerifyCode body) {
        settings.requireEnabled();
        return Result.success(verification.confirm(userId, body.challengeId(), body.code()));
    }

    @GetMapping("/api/ai-credits/me")
    public Result<Map<String, Object>> overview(@RequestAttribute Long userId) {
        settings.requireEnabled();
        return Result.success(tasks.overview(userId));
    }

    @PostMapping("/api/ai-credits/me/checkin")
    public Result<Map<String, Object>> checkin(@RequestAttribute Long userId, @RequestBody SignDate body) {
        settings.requireEnabled();
        var result = tasks.checkin(userId, body.signDate());
        result.put("overview", tasks.overview(userId));
        return Result.success(result);
    }

    @PostMapping("/api/ai-credits/me/tasks/{taskKey}/claim")
    public Result<Map<String, Object>> claim(@RequestAttribute Long userId, @PathVariable RewardTasks.Key taskKey,
                                            @RequestBody Claim body) {
        settings.requireEnabled();
        return Result.success(tasks.claim(userId, taskKey, body.periodStart()));
    }

    @GetMapping("/api/ai-credits/me/ledger")
    public Result<CreditLedger.Page> ledger(@RequestAttribute Long userId, @RequestParam(required=false) CreditLedger.Type type,
                                            @RequestParam(required=false) Long cursor, @RequestParam(required=false) Integer limit) {
        settings.requireEnabled();
        return Result.success(ledger.userPage(userId, type, cursor, limit));
    }
}
