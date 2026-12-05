package com.wujie.im.controller;

import com.wujie.im.common.JwtAuthInterceptor;
import com.wujie.im.common.Result;
import com.wujie.im.dto.ChannelSummary;
import com.wujie.im.entity.Channel;
import com.wujie.im.entity.ChannelJoinRequest;
import com.wujie.im.entity.ChannelMember;
import com.wujie.im.exception.BusinessException;
import com.wujie.im.service.ChannelService;
import com.wujie.im.service.ChannelInviteService;
import com.wujie.im.service.ChannelReportService;
import com.wujie.im.service.ChannelBroadcastPlanService;
import com.wujie.im.service.ChannelDiscussionSummaryService;
import com.wujie.im.service.ChannelMetricsService;
import com.wujie.im.service.DesktopSearchService;
import com.wujie.im.service.UserService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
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
    private DesktopSearchService desktopSearch;
    @Autowired
    private ChannelReportService reports;
    @Autowired
    private ChannelBroadcastPlanService broadcasts;
    @Autowired
    private ChannelMetricsService metrics;
    @Autowired
    private ChannelDiscussionSummaryService summaries;
    @Autowired
    private UserService userService;
    @Autowired
    private com.wujie.im.mapper.UserProfileMapper userProfileMapper;

    @PostMapping
    public Result<Channel> create(@RequestBody Map<String, Object> params, HttpServletRequest request) {
        Integer needAudit = params.get("needAudit") != null ? Integer.valueOf(params.get("needAudit").toString()) : null;
        return Result.success(channelService.createChannel(currentUserId(request),
                (String) params.get("name"),
                (String) params.get("description"),
                (String) params.get("avatar"),
                (String) params.get("type"),
                needAudit, (String) params.get("category")));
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

    @GetMapping("/directory")
    public Result<ChannelService.DirectoryPage> directory(@RequestParam(required = false) String keyword,
            @RequestParam(required = false) String category, @RequestParam(required = false) String cursor,
            HttpServletRequest request) {
        return Result.success(channelService.directory(currentUserId(request), keyword, category, cursor));
    }

    @GetMapping({"/invite/{code}", "/invite/{code}/preview"})
    public Result<Map<String, Object>> invitePreview(@PathVariable String code, HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        Channel channel = channelService.previewInvite(code);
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

    @GetMapping("/{id}/search")
    public Result<DesktopSearchService.Page> search(@PathVariable Long id, @RequestParam String keyword,
            @RequestParam(required = false) String stream, @RequestParam(required = false) String cursor,
            HttpServletRequest request) {
        Long userId = currentUserId(request);
        return Result.success(desktopSearch.searchChannel(userId, channelConversationId(userId, id), keyword, stream, cursor));
    }

    @GetMapping("/{id}/context/{messageId}")
    public Result<DesktopSearchService.Context> context(@PathVariable Long id, @PathVariable Long messageId,
            HttpServletRequest request) {
        Long userId = currentUserId(request);
        return Result.success(desktopSearch.context(userId, channelConversationId(userId, id), messageId));
    }

    private Long channelConversationId(Long userId, Long channelId) {
        var conversation = channelService.getChannelConversation(userId, channelId);
        if (conversation == null) throw BusinessException.forbidden("频道不可访问");
        return conversation.getId();
    }

    @PostMapping("/{id}/join")
    public Result<String> join(@PathVariable Long id,
                               @RequestBody(required = false) Map<String, Object> params,
                               HttpServletRequest request) {
        String reason = params != null ? (String) params.get("reason") : null;
        return Result.success(channelService.joinChannel(id, currentUserId(request), reason));
    }

    @PostMapping("/join/invite/{code}")
    public Result<String> joinByInvite(@PathVariable String code, HttpServletRequest request) {
        return Result.success(channelService.joinByInviteCode(code, currentUserId(request)).toString());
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

    @GetMapping("/applications")
    public Result<ChannelService.ApplicationPage> myApplications(@RequestParam(required = false) Long beforeId,
            HttpServletRequest request) {
        return Result.success(channelService.myApplications(currentUserId(request), beforeId));
    }

    @DeleteMapping("/applications/{requestId}")
    public Result<Void> withdrawApplication(@PathVariable Long requestId, HttpServletRequest request) {
        channelService.withdrawApplication(requestId, currentUserId(request));
        return Result.success();
    }

    @PostMapping("/joinRequest/{requestId}/handle")
    public Result<Void> handleJoinRequest(@PathVariable Long requestId,
                                          @RequestParam String action,
                                          HttpServletRequest request) {
        channelService.handleJoinRequest(requestId, currentUserId(request), action);
        return Result.success();
    }

    @GetMapping("/{id}/members")
    public Result<List<ChannelMember>> members(@PathVariable Long id, HttpServletRequest request) {
        channelService.requireChannelMember(id, currentUserId(request));
        return Result.success(fillMemberInfo(channelService.getMembers(id)));
    }

    @PutMapping("/{id}")
    public Result<Void> updateProfile(@PathVariable Long id,
                                      @RequestBody Map<String, Object> params,
                                      HttpServletRequest request) {
        Integer needAudit = params.get("needAudit") != null ? Integer.valueOf(params.get("needAudit").toString()) : null;
        channelService.updateProfile(id,
                (String) params.get("name"),
                (String) params.get("description"),
                (String) params.get("avatar"),
                needAudit,
                (String) params.get("category"),
                currentUserId(request));
        return Result.success();
    }

    @PutMapping("/{id}/announcement")
    public Result<Void> updateAnnouncement(@PathVariable Long id,
                                           @RequestBody Map<String, Object> params,
                                           HttpServletRequest request) {
        channelService.updateAnnouncement(id, (String) params.get("announcement"), currentUserId(request));
        return Result.success();
    }

    public record Preferences(Boolean pinned, Boolean muted) {}
    public record Pin(Long messageId) {}

    @PatchMapping("/{id}/preferences")
    public Result<Void> updatePreferences(@PathVariable Long id, @RequestBody Preferences preferences, HttpServletRequest request) {
        channelService.updatePreferences(id, currentUserId(request), preferences.pinned(), preferences.muted());
        return Result.success();
    }

    @PutMapping("/{id}/pin")
    public Result<Void> pin(@PathVariable Long id, @RequestBody Pin pin, HttpServletRequest request) {
        channelService.pinBroadcast(id, currentUserId(request), pin.messageId());
        return Result.success();
    }

    @PostMapping("/{id}/leave")
    public Result<Void> leave(@PathVariable Long id, HttpServletRequest request) {
        channelService.leave(id, currentUserId(request));
        return Result.success();
    }

    @DeleteMapping("/{id}/member/{userId}")
    public Result<Void> removeMember(@PathVariable Long id, @PathVariable Long userId, HttpServletRequest request) {
        channelService.removeMember(id, userId, currentUserId(request));
        return Result.success();
    }

    @PostMapping("/{id}/admin")
    public Result<Void> setAdmin(@PathVariable Long id,
                                 @RequestBody Map<String, Object> params,
                                 HttpServletRequest request) {
        channelService.setAdmin(id, Long.valueOf(params.get("userId").toString()),
                Boolean.TRUE.equals(params.get("isAdmin")) || Integer.valueOf(1).equals(params.get("isAdmin")),
                currentUserId(request));
        return Result.success();
    }

    @PostMapping("/{id}/transfer")
    public Result<Void> transfer(@PathVariable Long id,
                                 @RequestBody Map<String, Object> params,
                                 HttpServletRequest request) {
        channelService.transferOwnership(id, Long.valueOf(params.get("newOwnerId").toString()), currentUserId(request));
        return Result.success();
    }

    @DeleteMapping("/{id}")
    public Result<Void> dissolve(@PathVariable Long id, HttpServletRequest request) {
        channelService.dissolve(id, currentUserId(request));
        return Result.success();
    }

    @PostMapping("/{id}/invite/regenerate")
    public Result<String> regenerateInvite(@PathVariable Long id, HttpServletRequest request) {
        return Result.success(channelService.regenerateInviteCode(id, currentUserId(request)));
    }

    public record NewInvite(String note, Integer validDays, Integer maxUses) {}

    @GetMapping("/{id}/invites")
    public Result<List<ChannelInviteService.Invitation>> invites(@PathVariable Long id, HttpServletRequest request, HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        return Result.success(channelService.listInvites(id, currentUserId(request)));
    }

    @PostMapping("/{id}/invites")
    public Result<ChannelInviteService.Invitation> createInvite(@PathVariable Long id, @RequestBody NewInvite invite, HttpServletRequest request) {
        return Result.success(channelService.createInvite(id, currentUserId(request), invite.note(), invite.validDays(), invite.maxUses()));
    }

    @DeleteMapping("/{id}/invites/{inviteId}")
    public Result<Void> revokeInvite(@PathVariable Long id, @PathVariable Long inviteId, HttpServletRequest request) {
        channelService.revokeInvite(id, inviteId, currentUserId(request));
        return Result.success();
    }

    @PostMapping("/{id}/reports")
    public Result<String> report(@PathVariable Long id, @RequestBody ChannelReportService.Submission input, HttpServletRequest request) {
        return Result.success(reports.submit(currentUserId(request), id, input).id());
    }

    @GetMapping("/reports/mine")
    public Result<ChannelReportService.Page> myReports(@RequestParam(required = false) Long beforeId,
            HttpServletRequest request, HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        return Result.success(reports.mine(currentUserId(request), beforeId));
    }

    @GetMapping("/{id}/broadcast-plans")
    public Result<ChannelBroadcastPlanService.Page> plans(@PathVariable Long id, @RequestParam(required = false) Long beforeId,
            HttpServletRequest request) {
        return Result.success(broadcasts.list(id, currentUserId(request), beforeId));
    }

    @PostMapping("/{id}/broadcast-plans")
    public Result<ChannelBroadcastPlanService.Plan> createPlan(@PathVariable Long id,
            @RequestBody ChannelBroadcastPlanService.Input input, HttpServletRequest request) {
        return Result.success(broadcasts.create(id, currentUserId(request), input));
    }

    @PatchMapping("/{id}/broadcast-plans/{planId}")
    public Result<ChannelBroadcastPlanService.Plan> changePlan(@PathVariable Long id, @PathVariable Long planId,
            @RequestBody ChannelBroadcastPlanService.Change input, HttpServletRequest request) {
        return Result.success(broadcasts.change(id, currentUserId(request), planId, input));
    }

    @GetMapping("/{id}/metrics")
    public Result<ChannelMetricsService.Metrics> metrics(@PathVariable Long id, @RequestParam(defaultValue = "7") int days,
            HttpServletRequest request) {
        return Result.success(metrics.metrics(id, currentUserId(request), days));
    }

    @GetMapping("/{id}/discussion-summary")
    public Result<ChannelDiscussionSummaryService.View> summary(@PathVariable Long id, HttpServletRequest request) {
        return Result.success(summaries.view(id, currentUserId(request)));
    }

    public record SummaryRequest(String requestId) {}

    @PostMapping("/{id}/discussion-summary")
    public Result<ChannelDiscussionSummaryService.Published> generateSummary(@PathVariable Long id,
            @RequestBody SummaryRequest input, HttpServletRequest request) {
        return Result.success(summaries.generate(id, currentUserId(request), input.requestId()));
    }

    @PostMapping("/{id}/robot")
    public Result<Void> addRobot(@PathVariable Long id,
                                 @RequestBody Map<String, Object> params,
                                 HttpServletRequest request) {
        channelService.addRobot(id, Long.valueOf(params.get("robotId").toString()), currentUserId(request));
        return Result.success();
    }

    private List<ChannelMember> fillMemberInfo(List<ChannelMember> members) {
        for (ChannelMember member : members) {
            var user = userService.getUserById(member.getUserId());
            if (user == null) continue;
            member.setUsername(user.getUsername());
            member.setUserRole(user.getRole());
            var profile = userProfileMapper.selectOne(
                    new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<com.wujie.im.entity.UserProfile>()
                            .eq(com.wujie.im.entity.UserProfile::getUserId, user.getId()));
            if (profile != null) {
                member.setNickname(profile.getNickname());
                member.setAvatar(profile.getAvatar());
            }
        }
        return members;
    }

    private Long currentUserId(HttpServletRequest request) {
        return (Long) request.getAttribute(JwtAuthInterceptor.ATTR_USER_ID);
    }
}
