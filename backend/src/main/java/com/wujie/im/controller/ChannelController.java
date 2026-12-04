package com.wujie.im.controller;

import com.wujie.im.common.JwtAuthInterceptor;
import com.wujie.im.common.Result;
import com.wujie.im.dto.ChannelSummary;
import com.wujie.im.entity.Channel;
import com.wujie.im.entity.ChannelJoinRequest;
import com.wujie.im.entity.ChannelMember;
import com.wujie.im.service.ChannelService;
import com.wujie.im.service.UserService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import jakarta.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/channel")
public class ChannelController {
    @Autowired
    private ChannelService channelService;
    @Autowired
    private UserService userService;

    @PostMapping
    public Result<Channel> create(@RequestBody Map<String, Object> params, HttpServletRequest request) {
        Integer needAudit = params.get("needAudit") != null ? Integer.valueOf(params.get("needAudit").toString()) : null;
        return Result.success(channelService.createChannel(currentUserId(request),
                (String) params.get("name"),
                (String) params.get("description"),
                (String) params.get("avatar"),
                (String) params.get("type"),
                needAudit));
    }

    @GetMapping("/list")
    public Result<List<ChannelSummary>> list(HttpServletRequest request) {
        return Result.success(channelService.listForUser(currentUserId(request)));
    }

    @GetMapping("/square")
    public Result<List<Map<String, Object>>> square(@RequestParam(required = false) String keyword,
                                                    HttpServletRequest request) {
        Long userId = currentUserId(request);
        List<Map<String, Object>> result = new ArrayList<>();
        for (Channel channel : channelService.searchSquare(keyword)) {
            Map<String, Object> item = new HashMap<>();
            item.put("id", channel.getId());
            item.put("name", channel.getName());
            item.put("description", channel.getDescription());
            item.put("avatar", channel.getAvatar());
            item.put("needAudit", channel.getNeedAudit());
            item.put("memberCount", channelService.getMemberCount(channel.getId()));
            item.put("joined", channelService.getMemberRole(channel.getId(), userId) != null);
            result.add(item);
        }
        return Result.success(result);
    }

    @GetMapping("/invite/{code}")
    public Result<Map<String, Object>> invitePreview(@PathVariable String code) {
        Channel channel = channelService.findByInviteCode(code);
        if (channel == null) return Result.error("邀请链接无效");
        Map<String, Object> item = new HashMap<>();
        item.put("id", channel.getId());
        item.put("name", channel.getName());
        item.put("description", channel.getDescription());
        item.put("avatar", channel.getAvatar());
        item.put("type", channel.getType());
        item.put("memberCount", channelService.getMemberCount(channel.getId()));
        return Result.success(item);
    }

    @GetMapping("/{id}")
    public Result<Channel> detail(@PathVariable Long id, HttpServletRequest request) {
        Long userId = currentUserId(request);
        channelService.requireChannelMember(id, userId);
        Channel channel = channelService.requireChannel(id);
        ChannelMember member = channelService.getMemberRole(id, userId);
        if (!ChannelService.canBroadcast(member)) channel.setInviteCode(null);
        channel.setMemberCount((int) channelService.getMemberCount(id));
        return Result.success(channel);
    }

    @PostMapping("/{id}/join")
    public Result<String> join(@PathVariable Long id,
                               @RequestBody(required = false) Map<String, Object> params,
                               HttpServletRequest request) {
        String reason = params != null ? (String) params.get("reason") : null;
        return Result.success(channelService.joinChannel(id, currentUserId(request), reason));
    }

    @PostMapping("/join/invite/{code}")
    public Result<Void> joinByInvite(@PathVariable String code, HttpServletRequest request) {
        channelService.joinByInviteCode(code, currentUserId(request));
        return Result.success();
    }

    @GetMapping("/{id}/joinRequests")
    public Result<List<ChannelJoinRequest>> joinRequests(@PathVariable Long id, HttpServletRequest request) {
        channelService.requireChannelAdmin(id, currentUserId(request));
        List<ChannelJoinRequest> requests = channelService.getJoinRequests(id);
        for (ChannelJoinRequest req : requests) {
            var user = userService.getUserById(req.getUserId());
            if (user != null) {
                user.setPassword(null);
                req.setUsername(user.getUsername());
            }
        }
        return Result.success(requests);
    }

    @PostMapping("/joinRequest/{requestId}/handle")
    public Result<Void> handleJoinRequest(@PathVariable Long requestId,
                                          @RequestParam String action,
                                          HttpServletRequest request) {
        channelService.handleJoinRequest(requestId, currentUserId(request), action);
        return Result.success();
    }

    private Long currentUserId(HttpServletRequest request) {
        return (Long) request.getAttribute(JwtAuthInterceptor.ATTR_USER_ID);
    }
}
