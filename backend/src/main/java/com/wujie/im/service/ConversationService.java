package com.wujie.im.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.wujie.im.entity.Conversation;
import com.wujie.im.entity.Conversation.Visibility;
import com.wujie.im.entity.Message;
import com.wujie.im.mapper.ConversationMapper;
import com.wujie.im.websocket.WsHandler;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

@Slf4j
@Service
public class ConversationService {
    @Autowired
    private ConversationMapper conversationMapper;
    @Autowired private UserPreferenceService preferences;
    @Autowired private org.springframework.jdbc.core.JdbcTemplate db;

    @org.springframework.transaction.annotation.Transactional
    public Conversation getOrCreateSelf(Long userId) {
        db.queryForList("SELECT id FROM `user` WHERE id = ? FOR UPDATE", Long.class, userId);
        List<Long> ids = db.queryForList("SELECT conversation_id FROM self_conversation WHERE user_id = ?", Long.class, userId);
        if (!ids.isEmpty()) return requireAccess(userId, ids.get(0));
        Conversation conversation = new Conversation();
        conversation.setUserId(userId);
        conversation.setType("SELF");
        conversation.setTypeId(userId);
        conversation.setUnreadCount(0);
        conversationMapper.insert(conversation);
        db.update("INSERT INTO self_conversation(user_id, conversation_id) VALUES (?, ?)", userId, conversation.getId());
        return conversation;
    }
    @Autowired
    private com.wujie.im.mapper.MessageMapper messageMapper;
    @Autowired
    @org.springframework.context.annotation.Lazy
    private WsHandler wsHandler;

    @Autowired
    private com.wujie.im.mapper.GroupMemberMapper groupMemberMapper;
    @Autowired
    private ChannelService channelService;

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
        if (com.wujie.im.common.Constants.CONV_CHANNEL.equals(conv.getType())) {
            channelService.requireChannelMember(conv.getTypeId(), userId);
        }
        return conv;
    }

    public void requireChannelAdmin(Conversation conversation, Long userId) {
        channelService.requireChannelAdmin(conversation.getTypeId(), userId);
    }

    public void lockChannelConversation(Long userId, Long conversationId, boolean active) {
        Conversation conversation = conversationMapper.selectById(conversationId);
        if (conversation == null || !"CHANNEL".equals(conversation.getType())) return;
        if (!java.util.Objects.equals(userId, conversation.getUserId())) {
            throw com.wujie.im.exception.BusinessException.forbidden("无权访问该会话");
        }
        var channel = channelService.lockAvailable(conversation.getTypeId());
        channelService.requireChannelMember(channel.getId(), userId);
        if (active) ChannelService.requireActive(channel);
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
        return getConversations(userId, false);
    }

    public List<Conversation> getConversations(Long userId, boolean includeClosed) {
        List<Conversation> list = conversationMapper.selectList(
                new LambdaQueryWrapper<Conversation>()
                        .eq(Conversation::getUserId, userId)
                        .in(Conversation::getVisibility, includeClosed
                                ? List.of(Visibility.OPEN, Visibility.CLOSED) : List.of(Visibility.OPEN))
                        .orderByDesc(Conversation::getLastMessageTime));
        list.forEach(conversation -> {
            if ("SELF".equals(conversation.getType())) { conversation.setUnreadCount(0); return; }
            conversation.setUnreadCount(messageMapper.countUnread(conversation.getId()));
            conversation.setFirstUnreadId(messageMapper.firstUnreadId(conversation.getId()));
        });
        return list;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Conversation changeVisibility(Long userId, Long id, Visibility visibility) {
        lockChannelConversation(userId, id, false);
        Conversation conversation = conversationMapper.selectOne(new LambdaQueryWrapper<Conversation>()
                .eq(Conversation::getId, id).eq(Conversation::getUserId, userId).last("FOR UPDATE"));
        if (conversation == null) throw com.wujie.im.exception.BusinessException.forbidden("无权操作该会话");
        if (visibility == Visibility.OPEN && "GROUP".equals(conversation.getType())) {
            requireGroupMember(userId, conversation.getTypeId());
        }
        if (conversation.getVisibility() == visibility
                || (conversation.getVisibility() == Visibility.DELETED && visibility == Visibility.CLOSED)) {
            return conversation;
        }
        var update = new LambdaUpdateWrapper<Conversation>().eq(Conversation::getId, id)
                .set(Conversation::getVisibility, visibility);
        if (visibility == Visibility.DELETED) {
            // Shared messages can be stored under any participant's conversation.
            long cutoff = db.queryForObject("SELECT COALESCE(MAX(id), 0) FROM message", Long.class);
            update.set(Conversation::getHistoryClearedThrough, Math.max(conversation.historyCutoff(), cutoff))
                    .set(Conversation::getLastMessageId, null)
                    .set(Conversation::getLastMessageContent, null)
                    .set(Conversation::getLastMessageTime, null)
                    .set(Conversation::getUnreadCount, 0);
        }
        conversationMapper.update(null, update);
        return conversationMapper.selectById(id);
    }

    public void notifyVisibilityChanged(Conversation conversation) {
        wsHandler.sendToUser(conversation.getUserId(), "conversation_visibility_changed",
                Map.of("conversationId", conversation.getId(), "historyClearedThrough", conversation.historyCutoff()));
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
