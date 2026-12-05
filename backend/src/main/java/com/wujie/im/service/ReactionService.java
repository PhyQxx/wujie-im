package com.wujie.im.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.wujie.im.common.Constants;
import com.wujie.im.entity.ChannelMember;
import com.wujie.im.entity.Conversation;
import com.wujie.im.entity.Message;
import com.wujie.im.entity.MessageReaction;
import com.wujie.im.exception.BusinessException;
import com.wujie.im.mapper.ConversationMapper;
import com.wujie.im.mapper.MessageMapper;
import com.wujie.im.mapper.MessageReactionMapper;
import com.wujie.im.websocket.WsHandler;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class ReactionService {
    /** 一期固定常用表情（与前端 ReactionBar 面板同组），API 层同口径收紧。 */
    static final java.util.Set<String> ALLOWED_EMOJIS = java.util.Set.of("👍", "❤️", "😂", "🎉", "😮", "😢");

    @Autowired
    private MessageReactionMapper messageReactionMapper;
    @Autowired
    private MessageMapper messageMapper;
    @Autowired
    private ConversationMapper conversationMapper;
    @Autowired
    private ChannelService channelService;
    @Autowired
    @Lazy
    private WsHandler wsHandler;

    /** 输入 {messageId,userId,emoji} 行，聚合为 [{emoji,count,userIds}]，按 count 降序、emoji 升序。 */
    static List<Map<String, Object>> aggregate(List<Object[]> rows) {
        Map<String, List<Long>> byEmoji = new LinkedHashMap<>();
        for (Object[] row : rows) {
            byEmoji.computeIfAbsent((String) row[2], k -> new ArrayList<>()).add((Long) row[1]);
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map.Entry<String, List<Long>> entry : byEmoji.entrySet()) {
            out.add(Map.of("emoji", entry.getKey(), "count", entry.getValue().size(), "userIds", entry.getValue()));
        }
        out.sort(Comparator.comparingInt((Map<String, Object> m) -> (Integer) m.get("count")).reversed()
                .thenComparing(m -> (String) m.get("emoji")));
        return out;
    }

    private Message requireChannelMessage(Long userId, Long messageId) {
        if (messageId == null) throw BusinessException.badRequest("参数错误");
        Message msg = messageMapper.selectById(messageId);
        if (msg == null) throw BusinessException.badRequest("消息不存在");
        Conversation source = conversationMapper.selectById(msg.getConversationId());
        if (source == null || !Constants.CONV_CHANNEL.equals(source.getType())) {
            throw BusinessException.badRequest("仅频道消息支持表情回应");
        }
        channelService.requireChannelMember(source.getTypeId(), userId);
        return msg;
    }

    @Transactional(isolation = org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public Map<String, Object> toggleReaction(Long userId, Long messageId, String emoji) {
        if (!isValidEmoji(emoji)) throw BusinessException.badRequest("不支持的表情");
        Message msg = requireChannelMessage(userId, messageId);
        Conversation source = conversationMapper.selectById(msg.getConversationId());
        channelService.lockAvailable(source.getTypeId());
        channelService.requireChannelMember(source.getTypeId(), userId);
        MessageReaction existing = messageReactionMapper.selectOne(new LambdaQueryWrapper<MessageReaction>()
                .eq(MessageReaction::getMessageId, messageId)
                .eq(MessageReaction::getUserId, userId)
                .eq(MessageReaction::getEmoji, emoji));
        boolean active;
        if (existing != null) {
            messageReactionMapper.deleteById(existing.getId());
            active = false;
        } else {
            MessageReaction reaction = new MessageReaction();
            reaction.setMessageId(messageId);
            reaction.setUserId(userId);
            reaction.setEmoji(emoji);
            messageReactionMapper.insert(reaction);
            active = true;
        }
        pushReactionUpdate(source, msg);
        return Map.of("active", active);
    }

    public Map<String, Object> reactionsOf(Long userId, Long messageId) {
        Message msg = requireChannelMessage(userId, messageId);
        Conversation source = conversationMapper.selectById(msg.getConversationId());
        List<Map<String, Object>> reactions = aggregateByMessage(List.of(messageId)).getOrDefault(messageId, List.of());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("messageId", messageId);
        result.put("channelId", source.getTypeId());
        result.put("reactions", reactions);
        return result;
    }

    static boolean isValidEmoji(String emoji) {
        return emoji != null && !emoji.isBlank() && ALLOWED_EMOJIS.contains(emoji);
    }

    public Map<Long, List<Map<String, Object>>> aggregateByMessage(List<Long> messageIds) {
        if (messageIds == null || messageIds.isEmpty()) return Map.of();
        List<MessageReaction> reactions = messageReactionMapper.selectList(new LambdaQueryWrapper<MessageReaction>()
                .in(MessageReaction::getMessageId, messageIds).orderByAsc(MessageReaction::getId));
        if (reactions.isEmpty()) return Map.of();
        Map<Long, List<Object[]>> rowsByMessage = new LinkedHashMap<>();
        for (MessageReaction r : reactions) {
            rowsByMessage.computeIfAbsent(r.getMessageId(), k -> new ArrayList<>())
                    .add(new Object[]{r.getMessageId(), r.getUserId(), r.getEmoji()});
        }
        Map<Long, List<Map<String, Object>>> out = new LinkedHashMap<>();
        rowsByMessage.forEach((id, rows) -> out.put(id, aggregate(rows)));
        return out;
    }

    private void pushReactionUpdate(Conversation source, Message msg) {
        List<Map<String, Object>> reactions = aggregateByMessage(List.of(msg.getId())).getOrDefault(msg.getId(), List.of());
        String pushJson = cn.hutool.json.JSONUtil.toJsonStr(Map.of(
                "type", "reaction_update",
                "data", Map.of(
                        "messageId", msg.getId(),
                        "conversationId", source.getId(),
                        "channelId", source.getTypeId(),
                        "reactions", reactions)));
        for (ChannelMember m : channelService.getMembers(source.getTypeId())) {
            wsHandler.sendToUser(m.getUserId(), pushJson);
        }
    }
}
