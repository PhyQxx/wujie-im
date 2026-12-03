package com.wujie.im.controller;

import com.wujie.im.common.RateLimit;
import com.wujie.im.common.Result;
import com.wujie.im.service.SmtpSettingsService;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/smtp")
public class AdminSmtpController {
    private final SmtpSettingsService smtp;

    public AdminSmtpController(SmtpSettingsService smtp) {
        this.smtp = smtp;
    }

    @GetMapping
    public Result<SmtpSettingsService.View> get() {
        return Result.success(smtp.get());
    }

    @PutMapping
    public Result<SmtpSettingsService.View> save(@RequestBody SmtpSettingsService.Settings settings) {
        return Result.success(smtp.save(settings));
    }

    @PostMapping("/test")
    @RateLimit(permits = 5)
    public Result<Void> testConnection(@RequestBody SmtpSettingsService.Settings settings) {
        smtp.testConnection(settings);
        return Result.success();
    }

    @DeleteMapping
    public Result<SmtpSettingsService.View> clear() {
        return Result.success(smtp.clear());
    }
}
