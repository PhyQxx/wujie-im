package com.wujie.im.controller;

import com.wujie.im.common.Result;
import com.wujie.im.entity.GroupInfo;
import com.wujie.im.entity.GroupMember;
import com.wujie.im.entity.GroupJoinRequest;
import com.wujie.im.entity.User;
import com.wujie.im.mapper.UserMapper;
import com.wujie.im.service.GroupService;
import com.wujie.im.service.UserService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;
import java.util.*;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/group")
public class GroupController {
    @Autowired
    private GroupService groupService;
    @Autowired
    private com.wujie.im.service.ConversationService conversationService;
    @Autowired
    private UserMapper userMapper;
    @Autowired
    private UserService userService;
    @Autowired
    private org.redisson.api.RedissonClient redissonClient;

    @PostMapping("/create")
    public Result<GroupInfo> createGroup(@RequestBody Map<String, Object> params,
                                         jakarta.servlet.http.HttpServletRequest request) {
        return Result.success(groupService.createGroup(
                (String) params.get("name"),
                (String) params.get("avatar"),
                (String) params.get("type"),
                currentUserId(request)
        ));
    }

    @GetMapping("/list/{userId}")
    public Result<List<GroupInfo>> getUserGroups(@PathVariable Long userId,
                                                 jakarta.servlet.http.HttpServletRequest request) {
        userId = currentUserId(request);
        List<GroupInfo> groups = groupService.getUserGroups(userId);
        for (GroupInfo g : groups) {
            User owner = userMapper.selectById(g.getOwnerId());
            if (owner != null) g.setOwnerName(owner.getUsername());
            g.setMemberCount(groupService.getGroupMemberIds(g.getId()).size());
        }
        return Result.success(groups);
    }

    @GetMapping("/recommended/{userId}")
    public Result<List<GroupInfo>> getRecommendedGroups(@PathVariable Long userId, jakarta.servlet.http.HttpServletRequest request) {
        userId = currentUserId(request);
        List<GroupInfo> groups = groupService.getRecommendedGroups(userId);
        for (GroupInfo g : groups) {
            User owner = userMapper.selectById(g.getOwnerId());
            if (owner != null) g.setOwnerName(owner.getUsername());
            g.setMemberCount(groupService.getGroupMemberIds(g.getId()).size());
        }
        return Result.success(groups);
    }

    @GetMapping("/{groupId}")
    public Result<GroupInfo> getGroup(@PathVariable Long groupId) {
        return Result.success(groupService.getGroupById(groupId));
    }

    @GetMapping("/members/{groupId}")
    public Result<List<Map<String, Object>>> getGroupMembers(@PathVariable Long groupId, jakarta.servlet.http.HttpServletRequest request) {
        conversationService.requireGroupMember(currentUserId(request), groupId);
        List<GroupMember> members = groupService.getGroupMembers(groupId);
        List<Map<String, Object>> result = new ArrayList<>();
        for (GroupMember m : members) {
            User user = userService.getUserById(m.getUserId());
            Map<String, Object> item = new HashMap<>();
            item.put("id", m.getId());
            item.put("userId", m.getUserId());
            item.put("role", m.getRole());
            item.put("muted", m.getMuted());
            item.put("mutedUntil", m.getMutedUntil());
            item.put("joinTime", m.getJoinTime());
            if (user != null) {
                item.put("user", user);
            }
            result.add(item);
        }
        return Result.success(result);
    }

    @PostMapping("/join")
    public Result<Void> joinGroup(@RequestBody Map<String, Object> params, jakarta.servlet.http.HttpServletRequest request) {
        groupService.joinGroup(
                Long.valueOf(params.get("groupId").toString()),
                currentUserId(request),
                (String) params.get("reason")
        );
        return Result.success();
    }

    @GetMapping("/join-requests/{groupId}")
    public Result<List<GroupJoinRequest>> getJoinRequests(@PathVariable Long groupId, jakarta.servlet.http.HttpServletRequest request) {
        GroupMember member = groupService.getMemberRole(groupId, currentUserId(request));
        if (member == null || (!"OWNER".equals(member.getRole()) && !"ADMIN".equals(member.getRole()))) {
            throw com.wujie.im.exception.BusinessException.forbidden("无权查看入群申请");
        }
        List<GroupJoinRequest> requests = groupService.getJoinRequests(groupId);
        for (GroupJoinRequest req : requests) {
            User user = userService.getUserById(req.getUserId());
            if (user != null) {
                user.setPassword(null);
                req.setFromUser(user);
            }
        }
        return Result.success(requests);
    }

    @GetMapping("/my-requests/{userId}")
    public Result<List<GroupJoinRequest>> getUserJoinRequests(@PathVariable Long userId, jakarta.servlet.http.HttpServletRequest request) {
        userId = currentUserId(request);
        return Result.success(groupService.getUserJoinRequests(userId));
    }

    @GetMapping("/admin-requests/{userId}")
    public Result<List<GroupJoinRequest>> getAdminPendingRequests(@PathVariable Long userId, jakarta.servlet.http.HttpServletRequest request) {
        userId = currentUserId(request);
        List<GroupJoinRequest> requests = groupService.getAdminPendingRequests(userId);
        for (GroupJoinRequest req : requests) {
            GroupInfo group = groupService.getGroupById(req.getGroupId());
            if (group != null) req.setGroupName(group.getName());
            User user = userService.getUserById(req.getUserId());
            if (user != null) {
                user.setPassword(null);
                req.setFromUser(user);
            }
        }
        return Result.success(requests);
    }

    @PutMapping("/join-request/{requestId}")
    public Result<Void> handleJoinRequest(@PathVariable Long requestId,
                                          @RequestParam Long reviewerId,
                                          @RequestParam String action, jakarta.servlet.http.HttpServletRequest request) {
        reviewerId = currentUserId(request);
        groupService.handleJoinRequest(requestId, reviewerId, action);
        return Result.success();
    }

    @PutMapping("/update/{groupId}")
    public Result<Void> updateGroup(@PathVariable Long groupId,
                                    @RequestBody Map<String, Object> params,
                                    @RequestParam Long operatorId, jakarta.servlet.http.HttpServletRequest request) {
        operatorId = currentUserId(request);
        Integer needAudit = params.get("needAudit") != null ? Integer.valueOf(params.get("needAudit").toString()) : null;
        groupService.updateGroup(
                groupId,
                (String) params.get("name"),
                (String) params.get("avatar"),
                (String) params.get("announcement"),
                needAudit,
                operatorId
        );
        return Result.success();
    }

    @PostMapping("/invite/{groupId}")
    public Result<Void> inviteMembers(@PathVariable Long groupId,
                                       @RequestBody Map<String, Object> params,
                                       @RequestParam Long inviterId, jakarta.servlet.http.HttpServletRequest request) {
        inviterId = currentUserId(request);
        @SuppressWarnings("unchecked")
        List<Number> userIds = (List<Number>) params.get("userIds");
        List<Long> ids = userIds.stream().map(Number::longValue).toList();
        groupService.inviteMembers(groupId, ids, inviterId);
        return Result.success();
    }

    @DeleteMapping("/member/{groupId}/{userId}")
    public Result<Void> removeMember(@PathVariable Long groupId,
                                      @PathVariable Long userId,
                                      @RequestParam Long operatorId, jakarta.servlet.http.HttpServletRequest request) {
        operatorId = currentUserId(request);
        groupService.removeMember(groupId, userId, operatorId);
        return Result.success();
    }

    @PostMapping("/leave/{groupId}")
    public Result<Void> leaveGroup(@PathVariable Long groupId, @RequestParam Long userId, jakarta.servlet.http.HttpServletRequest request) {
        userId = currentUserId(request);
        groupService.leaveGroup(groupId, userId);
        return Result.success();
    }

    @PutMapping("/mute/{groupId}/{targetUserId}")
    public Result<Void> muteMember(@PathVariable Long groupId,
                                    @PathVariable Long targetUserId,
                                    @RequestParam(required = false) Integer minutes,
                                    @RequestParam Long operatorId, jakarta.servlet.http.HttpServletRequest request) {
        operatorId = currentUserId(request);
        groupService.muteMember(groupId, targetUserId, minutes, operatorId);
        return Result.success();
    }

    @PutMapping("/unmute/{groupId}/{targetUserId}")
    public Result<Void> unmuteMember(@PathVariable Long groupId,
                                      @PathVariable Long targetUserId,
                                      @RequestParam Long operatorId, jakarta.servlet.http.HttpServletRequest request) {
        operatorId = currentUserId(request);
        groupService.unmuteMember(groupId, targetUserId, operatorId);
        return Result.success();
    }

    @PutMapping("/admin/{groupId}/{targetUserId}")
    public Result<Void> setAdmin(@PathVariable Long groupId,
                                  @PathVariable Long targetUserId,
                                  @RequestParam Long operatorId,
                                  @RequestParam boolean isAdmin, jakarta.servlet.http.HttpServletRequest request) {
        operatorId = currentUserId(request);
        groupService.setAdmin(groupId, targetUserId, operatorId, isAdmin);
        return Result.success();
    }

    @PutMapping("/mute-all/{groupId}")
    public Result<Void> muteGroup(@PathVariable Long groupId, @RequestParam boolean mute, @RequestParam Long operatorId, jakarta.servlet.http.HttpServletRequest request) {
        operatorId = currentUserId(request);
        groupService.muteGroup(groupId, mute, operatorId);
        return Result.success();
    }

    @PutMapping("/pin/{groupId}/{messageId}")
    public Result<Void> pinMessage(@PathVariable Long groupId, @PathVariable Long messageId, @RequestParam Long operatorId, jakarta.servlet.http.HttpServletRequest request) {
        operatorId = currentUserId(request);
        groupService.pinMessage(groupId, messageId, operatorId);
        return Result.success();
    }

    @PutMapping("/transfer/{groupId}")
    public Result<Void> transferOwnership(@PathVariable Long groupId, @RequestParam Long newOwnerId, @RequestParam Long operatorId, jakarta.servlet.http.HttpServletRequest request) {
        operatorId = currentUserId(request);
        groupService.transferOwnership(groupId, newOwnerId, operatorId);
        return Result.success();
    }

    @GetMapping("/invite-token/{groupId}")
    public Result<String> getInviteToken(@PathVariable Long groupId, @RequestParam Long operatorId, jakarta.servlet.http.HttpServletRequest request) {
        operatorId = currentUserId(request);
        return Result.success(groupService.generateInviteToken(groupId, operatorId));
    }

    @GetMapping("/invite-info/{token}")
    public Result<GroupInfo> getInviteInfo(@PathVariable String token) {
        Object groupIdObj = redissonClient.getBucket("group_invite:" + token).get();
        if (groupIdObj == null) return Result.error("邀请链接已失效");
        Long groupId = Long.valueOf(groupIdObj.toString());
        GroupInfo group = groupService.getGroupById(groupId);
        if (group != null) {
            group.setMemberCount(groupService.getGroupMemberIds(groupId).size());
        }
        return Result.success(group);
    }

    @PostMapping("/join-by-token")
    public Result<Void> joinByToken(@RequestBody Map<String, Object> params, jakarta.servlet.http.HttpServletRequest request) {
        groupService.joinByInviteToken(
                (String) params.get("token"),
                currentUserId(request)
        );
        return Result.success();
    }

    @DeleteMapping("/{groupId}")
    public Result<Void> dissolveGroup(@PathVariable Long groupId, @RequestParam Long userId, jakarta.servlet.http.HttpServletRequest request) {
        userId = currentUserId(request);
        groupService.dissolveGroup(groupId, userId);
        return Result.success();
    }
    private Long currentUserId(jakarta.servlet.http.HttpServletRequest request) {
        return (Long) request.getAttribute(com.wujie.im.common.JwtAuthInterceptor.ATTR_USER_ID);
    }
}
