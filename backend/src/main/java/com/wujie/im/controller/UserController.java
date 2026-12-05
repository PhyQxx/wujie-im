package com.wujie.im.controller;

import com.wujie.im.common.Result;
import com.wujie.im.common.RateLimit;
import com.wujie.im.entity.User;
import com.wujie.im.entity.UserProfile;
import com.wujie.im.service.UserService;
import com.wujie.im.service.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/user")
public class UserController {
    @Autowired
    private UserService userService;
    @Autowired private AuthService authService;
    @Autowired private com.wujie.im.service.UserPreferenceService preferences;
    @Autowired private com.wujie.im.websocket.WsHandler wsHandler;
    @GetMapping("/preferences")
    public Result<Map<String,Boolean>> preferences(jakarta.servlet.http.HttpServletRequest request) {
        return Result.success(preferences.get(currentUserId(request)));
    }
    @PutMapping("/preferences")
    public Result<Void> preferences(@RequestBody Map<String,Boolean> values, jakarta.servlet.http.HttpServletRequest request) {
        preferences.save(currentUserId(request),values);
        wsHandler.refreshPresence(currentUserId(request));
        return Result.success();
    }


    @GetMapping("/list")
    public Result<List<User>> listUsers(@RequestParam(required = false) String keyword,
                                         @RequestParam(required = false) Long excludeId) {
        return Result.success(userService.listUsers(keyword, excludeId));
    }

    @GetMapping("/{id}")
    public Result<User> getUserById(@PathVariable Long id, HttpServletRequest request) {
        User user = userService.getUserById(id, id.equals(currentUserId(request)));
        if (user == null) return Result.error(404, "用户不存在");
        return Result.success(user);
    }

    @RateLimit(permits = 10)
    @PutMapping("/account-setup")
    public Result<Void> completeAccountSetup(@RequestBody Map<String, String> params, HttpServletRequest request) {
        authService.completeChannelSignup(currentUserId(request), params.get("email"), params.get("password"));
        return Result.success();
    }

    @PutMapping("/status")
    public Result<Void> updateStatus(@RequestBody Map<String, String> params, jakarta.servlet.http.HttpServletRequest request) {
        Long userId = currentUserId(request);
        String status = params.get("status");
        userService.updateStatus(userId, status);
        return Result.success();
    }

    @GetMapping("/profile/{userId}")
    public Result<UserProfile> getProfile(@PathVariable Long userId) {
        return Result.success(userService.getProfile(userId));
    }

    @PutMapping("/profile")
    public Result<Void> updateProfile(@RequestBody UserProfile profile,
                                      jakarta.servlet.http.HttpServletRequest request) {
        // 只能改自己的资料：userId 以 token 为准
        profile.setUserId(currentUserId(request));
        userService.updateProfile(profile);
        return Result.success();
    }

    @GetMapping("/debug-token")
    public Result<Map<String, Object>> debugToken(@RequestHeader("Authorization") String auth) {
        String token = auth.replace("Bearer ", "");
        try {
            var claims = com.wujie.im.common.JwtUtil.class.getDeclaredField("secret");
            claims.setAccessible(true);
            return Result.success(Map.of(
                "tokenLength", token.length(),
                "tokenPrefix", token.substring(0, Math.min(50, token.length())),
                "note", "需要重启后端使代码生效"
            ));
        } catch (Exception e) {
            return Result.success(Map.of("error", e.getMessage()));
        }
    }
    private Long currentUserId(jakarta.servlet.http.HttpServletRequest request) {
        return (Long) request.getAttribute(com.wujie.im.common.JwtAuthInterceptor.ATTR_USER_ID);
    }
}
