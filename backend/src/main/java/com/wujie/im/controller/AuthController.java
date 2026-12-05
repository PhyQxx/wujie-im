package com.wujie.im.controller;

import com.wujie.im.common.Result;
import com.wujie.im.common.RateLimit;
import com.wujie.im.service.AuthService;
import com.wujie.im.service.PasswordResetService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    @Autowired
    private AuthService authService;
    @Autowired
    private PasswordResetService passwordResetService;

    @RateLimit(permits = 10)
    @PostMapping("/register")
    public Result<Map<String, String>> register(@RequestBody Map<String, String> params) {
        return Result.success("注册成功", authService.register(
                params.get("username"), params.get("password"), params.get("phone"), params.get("email"),
                params.get("nickname"), params.get("userType"), params.get("inviteCode")));
    }

    @PostMapping("/login")
    public Result<Map<String, String>> login(@RequestBody Map<String, String> params) {
        try {
            return Result.success(authService.login(params.get("username"), params.get("password")));
        } catch (RuntimeException e) {
            return Result.error(401, e.getMessage());
        }
    }

    @RateLimit(permits = 10)
    @PostMapping("/channel-signup")
    public Result<Map<String, String>> registerForChannel(@RequestBody Map<String, String> params) {
        return Result.success(authService.registerForChannel(params.get("code"), params.get("signupKey")));
    }

    @PostMapping("/refresh")
    public Result<Map<String, String>> refresh(@RequestBody Map<String, String> params) {
        try {
            return Result.success(authService.refresh(params.get("refreshToken")));
        } catch (RuntimeException e) {
            return Result.error(401, e.getMessage());
        }
    }

    @RateLimit(permits = 5)
    @PostMapping("/password-reset/code")
    public Result<Void> sendPasswordResetCode(@RequestBody Map<String, String> params) {
        passwordResetService.sendCode(params.get("username"), params.get("email"));
        return Result.success();
    }

    @RateLimit(permits = 20)
    @PostMapping("/password-reset")
    public Result<Void> resetPassword(@RequestBody Map<String, String> params) {
        passwordResetService.resetPassword(params.get("username"), params.get("email"),
                params.get("code"), params.get("newPassword"));
        return Result.success();
    }

    @GetMapping("/debug-verify")
    public Result<Map<String, Object>> debugVerify(@RequestParam String token) {
        try {
            boolean valid = authService.validateToken(token);
            Long userId = authService.getUserIdFromToken(token);
            return Result.success(Map.of("valid", valid, "userId", userId, "tokenPrefix", token.substring(0, Math.min(50, token.length()))));
        } catch (Exception e) {
            return Result.success(Map.of("valid", false, "error", e.getClass().getSimpleName() + ": " + e.getMessage()));
        }
    }
}
