package com.wujie.im.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.wujie.im.entity.Conversation;
import com.wujie.im.entity.Message;
import com.wujie.im.mapper.ConversationMapper;
import com.wujie.im.websocket.WsHandler;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.List;

@Slf4j
@Service
public class ConversationService {
    @Autowired
    private ConversationMapper conversationMapper;
    @Autowired private UserPreferenceService preferences;
    @Autowired
    private com.wujie.im.mapper.MessageMapper messageMapper;
    @Autowired
    @org.springframework.context.annotation.Lazy
    private WsHandler wsHandler;

    @Autowired
    private com.wujie.im.mapper.GroupMemberMapper groupMemberMapper;

    public void requireGroupMember(Long userId, Long groupId) {
        if (userId == null || groupId == null || groupMemberMapper.selectCount(
                new LambdaQueryWrapper<com.wujie.im.entity.GroupMember>()
                        .eq(com.wujie.im.entity.GroupMember::getUserId, userId)
                        .eq(com.wujie.im.entity.GroupMember::getGroupId, groupId)) == 0) {
            throw com.wujie.im.exception.BusinessException.forbidden("无权访问该群聊");
        }
    }

    public Conversation requireAccess(Long userId, Long conversationId) {
        Conversation conv = conversationMapper.selectById(conversationId);
        if (conv == null || userId == null || !userId.equals(conv.getUserId())) {
            throw com.wujie.im.exception.BusinessException.forbidden("无权访问该会话");
        }
        if ("GROUP".equals(conv.getType())) requireGroupMember(userId, conv.getTypeId());
        return conv;
    }

    public Conversation findSingleConversation(Long userId, Long otherUserId) {
        List<Conversation> list = conversationMapper.selectList(
                new LambdaQueryWrapper<Conversation>()
                        .eq(Conversation::getUserId, userId)
                        .eq(Conversation::getType, "SINGLE")
                        .eq(Conversation::getTypeId, otherUserId)
                        .last("LIMIT 1"));
        return list.isEmpty() ? null : list.get(0);
    }

    public Conversation getConversationByTypeId(Long typeId) {
        List<Conversation> list = conversationMapper.selectList(
                new LambdaQueryWrapper<Conversation>()
                        .eq(Conversation::getUserId, typeId)
                        .eq(Conversation::getType, "SINGLE")
                        .last("LIMIT 1")
        );
        return list.isEmpty() ? null : list.get(0);
    }

    public List<Conversation> getConversations(Long userId) {
        List<Conversation> list = conversationMapper.selectList(
                new LambdaQueryWrapper<Conversation>()
                        .eq(Conversation::getUserId, userId)
                        .orderByDesc(Conversation::getLastMessageTime));
        list.forEach(conversation -> {
            conversation.setUnreadCount(messageMapper.countUnread(conversation.getId()));
            conversation.setFirstUnreadId(messageMapper.firstUnreadId(conversation.getId()));
        });
        return list;
    }

    public Conversation getOrCreateSingleConversation(Long userId, Long otherUserId) {
        if (userId == null || otherUserId == null) {
            log.error("getOrCreateSingleConversation failed: userId={}, otherUserId={}", userId, otherUserId);
            throw new RuntimeException("参数缺失，无法创建会话");
        }

        List<Conversation> list = conversationMapper.selectList(
                new LambdaQueryWrapper<Conversation>()
                        .eq(Conversation::getUserId, userId)
                        .eq(Conversation::getType, "SINGLE")
                        .eq(Conversation::getTypeId, otherUserId)
        );
        if (!list.isEmpty()) return list.get(0);
        if (!preferences.get(otherUserId).get("allowPm")) {
            // A reply to a conversation started by the recipient is still allowed.
            Conversation initiated = findSingleConversation(otherUserId, userId);
            if (initiated == null) throw com.wujie.im.exception.BusinessException.forbidden("对方不允许发起新的私聊");
        }
        Conversation conv = new Conversation();
        conv.setType("SINGLE");
        conv.setTypeId(otherUserId);
        conv.setUserId(userId);
        conv.setUnreadCount(0);
        conversationMapper.insert(conv);
        return conv;
    }
    public Conversation getConversationById(Long id) {
        return conversationMapper.selectById(id);
    }

    public void updateLastMessage(Long conversationId, Long messageId, String content) {
        Conversation conv = conversationMapper.selectById(conversationId);
        if (conv != null) {
            conv.setLastMessageId(messageId);
            conv.setLastMessageContent(content.length() > 500 ? content.substring(0, 500) : content);
            conv.setLastMessageTime(java.time.LocalDateTime.now());
            conversationMapper.updateById(conv);
        }
    }

    public Conversation getOrCreateGroupConversation(Long userId, Long groupId) {
        if (userId == null || groupId == null) {
            log.error("getOrCreateGroupConversation failed: userId={}, groupId={}", userId, groupId);
            throw new RuntimeException("参数缺失，无法创建会话");
        }
        List<Conversation> list = conversationMapper.selectList(
                new LambdaQueryWrapper<Conversation>()
                        .eq(Conversation::getUserId, userId)
                        .eq(Conversation::getType, "GROUP")
                        .eq(Conversation::getTypeId, groupId)
        );
        if (!list.isEmpty()) return list.get(0);

        Conversation conv = new Conversation();
        conv.setType("GROUP");
        conv.setTypeId(groupId);
        conv.setUserId(userId);
        conv.setUnreadCount(0);
        conversationMapper.insert(conv);
        return conv;
    }

    public Conversation getGroupConversation(Long userId, Long groupId) {
        List<Conversation> list = conversationMapper.selectList(
                new LambdaQueryWrapper<Conversation>()
                        .eq(Conversation::getUserId, userId)
                        .eq(Conversation::getType, "GROUP")
                        .eq(Conversation::getTypeId, groupId)
        );
        return list.isEmpty() ? null : list.get(0);
    }

    public void sendMessageToUser(Long userId, Message msg) {
        wsHandler.sendToUser(userId, "message", msg);
    }
}
