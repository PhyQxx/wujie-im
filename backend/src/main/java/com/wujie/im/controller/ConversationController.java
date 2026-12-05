package com.wujie.im.controller;

import com.wujie.im.common.Result;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.wujie.im.entity.Conversation;
import com.wujie.im.entity.Conversation.Visibility;
import com.wujie.im.entity.GroupInfo;
import com.wujie.im.entity.Message;
import com.wujie.im.entity.User;
import com.wujie.im.entity.UserProfile;
import com.wujie.im.mapper.GroupInfoMapper;
import com.wujie.im.mapper.UserMapper;
import com.wujie.im.mapper.UserProfileMapper;
import com.wujie.im.service.ConversationService;
import com.wujie.im.service.MessageService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/conversation")
public class ConversationController {
    @Autowired private com.wujie.im.service.UserPreferenceService preferences;
    @Autowired
    private ConversationService conversationService;
    @Autowired
    private MessageService messageService;
    @Autowired
    private UserMapper userMapper;
    @Autowired
    private UserProfileMapper userProfileMapper;
    @Autowired
    private GroupInfoMapper groupInfoMapper;

    public record VisibilityChange(Visibility visibility, long historyClearedThrough) {}

    @GetMapping("/list/{userId}")
    public Result<List<Conversation>> getConversations(@PathVariable Long userId,
            @RequestParam(defaultValue = "false") boolean includeClosed, jakarta.servlet.http.HttpServletRequest request) {
        userId = currentUserId(request);
        List<Conversation> list = conversationService.getConversations(userId, includeClosed);
        // 填充目标用户/群组信息
        for (Conversation conv : list) {
            if ("SINGLE".equals(conv.getType())) {
                fillTargetUser(conv);
            } else if ("GROUP".equals(conv.getType())) {
                GroupInfo group = groupInfoMapper.selectById(conv.getTypeId());
                conv.setGroupInfo(group);
            }
        }
        return Result.success(list);
    }

    @PostMapping("/single")
    public Result<Conversation> createSingleConversation(@RequestBody Map<String, Object> params,
                                                         jakarta.servlet.http.HttpServletRequest request) {
        // 身份以 token 为准
        Long userId = currentUserId(request);
        Conversation conv = conversationService.getOrCreateSingleConversation(
                userId, toLong(params.get("otherUserId"))
        );
        conv = reopen(conv);
        fillTargetUser(conv);
        return Result.success(conv);
    }

    @PostMapping("/group")
    public Result<Conversation> createGroupConversation(@RequestBody Map<String, Object> params,
                                                        jakarta.servlet.http.HttpServletRequest request) {
        Long userId = currentUserId(request);
        conversationService.requireGroupMember(userId, toLong(params.get("groupId")));
        Conversation conv = conversationService.getOrCreateGroupConversation(
                userId, toLong(params.get("groupId"))
        );
        conv = reopen(conv);
        GroupInfo group = groupInfoMapper.selectById(conv.getTypeId());
        conv.setGroupInfo(group);
        return Result.success(conv);
    }

    @PutMapping("/{id}/visibility")
    public Result<VisibilityChange> changeVisibility(@PathVariable Long id, @RequestParam Visibility visibility,
                                                      jakarta.servlet.http.HttpServletRequest request) {
        Conversation conversation = conversationService.changeVisibility(currentUserId(request), id, visibility);
        conversationService.notifyVisibilityChanged(conversation);
        return Result.success(new VisibilityChange(conversation.getVisibility(), conversation.historyCutoff()));
    }

    private void fillTargetUser(Conversation conversation) {
        User target = userMapper.selectById(conversation.getTypeId());
        if (target == null) return;
        target.setPassword(null);
        preferences.maskPresence(target);
        UserProfile profile = userProfileMapper.selectOne(
                new LambdaQueryWrapper<UserProfile>().eq(UserProfile::getUserId, target.getId()));
        if (profile != null) target.setNickname(profile.getNickname());
        conversation.setTargetUser(target);
    }

    private Conversation reopen(Conversation conversation) {
        if (conversation.getVisibility() == null || conversation.getVisibility() == Visibility.OPEN) return conversation;
        Conversation opened = conversationService.changeVisibility(conversation.getUserId(), conversation.getId(), Visibility.OPEN);
        conversationService.notifyVisibilityChanged(opened);
        return opened;
    }

    @GetMapping("/{id}/messages")
    public Result<List<Message>> getMessages(
            @PathVariable Long id,
            @RequestParam(required = false) Long beforeId,
            @RequestParam(required = false) String stream,
            @RequestParam(required = false) Long topicId,
            @RequestParam(defaultValue = "50") int limit, jakarta.servlet.http.HttpServletRequest request) {
        Conversation conv = conversationService.requireAccess(currentUserId(request), id);
        limit = Math.max(1, Math.min(limit, 100));
        if (topicId != null) return Result.success(messageService.getVisibleTopic(conv, topicId, beforeId, limit));
        if ((stream == null || stream.isBlank()) && "CHANNEL".equals(conv.getType())) stream = "BROADCAST";
        return Result.success(messageService.getVisibleHistory(conv, beforeId, limit, stream));
    }

    private Long toLong(Object val) {
        if (val == null) return null;
        if (val instanceof Long) return (Long) val;
        if (val instanceof Integer) return ((Integer) val).longValue();
        return Long.parseLong(val.toString());
    }
    private Long currentUserId(jakarta.servlet.http.HttpServletRequest request) {
        return (Long) request.getAttribute(com.wujie.im.common.JwtAuthInterceptor.ATTR_USER_ID);
    }
}
