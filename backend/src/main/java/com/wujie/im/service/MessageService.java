package com.wujie.im.service;

import cn.hutool.json.JSONUtil;
import cn.hutool.json.JSONObject;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.wujie.im.entity.*;
import com.wujie.im.mapper.*;
import com.wujie.im.service.sticker.StickerMessages;
import com.wujie.im.exception.BusinessException;
import com.wujie.im.common.Constants;
import com.wujie.im.websocket.WsHandler;
import com.wujie.im.event.MessageSentEvent;
import com.wujie.im.event.MessageRecalledEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.*;

@Slf4j
@Service
public class MessageService {
    @Autowired
    private MessageMapper messageMapper;
    @Autowired
    private ConversationMapper conversationMapper;
    @Autowired
    private MessageReadMapper messageReadMapper;
    @Autowired
    private GroupMemberMapper groupMemberMapper;
    @Autowired
    private WsHandler wsHandler;
    @Autowired
    private ConversationService conversationService;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @Autowired
    private GroupService groupService;
    @Autowired
    private ApplicationEventPublisher eventPublisher;
    @Autowired
    private UserMapper userMapper;
    @Autowired
    private UserProfileMapper userProfileMapper;
    @Autowired
    @org.springframework.context.annotation.Lazy
    private RobotMessageHandler robotMessageHandler;
    @Autowired
    private com.wujie.im.util.SensitiveWordFilter sensitiveWordFilter;
    @Autowired
    private ChannelService channelService;
    @Autowired
    private ReactionService reactionService;

    @org.springframework.beans.factory.annotation.Value("${wujie.desktop.enabled:false}")
    private boolean desktopEnabled;
    @Autowired private DesktopAttachmentService attachments;
    @Autowired private StickerMessages stickers;
    @Autowired @org.springframework.context.annotation.Lazy private DesktopWorkflowService desktopWorkflow;

    @Autowired private com.wujie.im.service.growth.GrowthSettings growthSettings;
    @Autowired private com.wujie.im.service.growth.GrowthOutbox growthOutbox;

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Message sendMessage(Long senderId, Long conversationId, String content, String contentType) {
        return sendMessage(senderId, conversationId, content, contentType, null, null);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Message sendMessage(Long senderId, Long conversationId, String content, String contentType, String metaStr) {
        return sendMessage(senderId, conversationId, content, contentType, metaStr, null);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Message sendMessage(Long senderId, Long conversationId, String content, String contentType, String metaStr, Long replyId) {
        return sendMessage(senderId, conversationId, content, contentType, metaStr, replyId, List.of());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Message sendMessage(Long senderId, Long conversationId, String content, String contentType,
                               String metaStr, Long replyId, List<Long> attachmentIds) {
        return sendMessage(senderId, conversationId, content, contentType, metaStr, replyId, attachmentIds, null);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Message sendMessage(Long senderId, Long conversationId, String content, String contentType,
                               String metaStr, Long replyId, List<Long> attachmentIds, Long stickerItemId) {
        return sendMessage(senderId, conversationId, content, contentType, metaStr, replyId, attachmentIds, stickerItemId, null);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Message sendMessage(Long senderId, Long conversationId, String content, String contentType,
                               String metaStr, Long replyId, List<Long> attachmentIds, Long stickerItemId, String stream) {
        return sendMessage(senderId, conversationId, content, contentType, metaStr, replyId, attachmentIds, stickerItemId, stream, false);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    Message sendMessage(Long senderId, Long conversationId, String content, String contentType,
                        String metaStr, Long replyId, List<Long> attachmentIds, Long stickerItemId, String stream, boolean systemBroadcast) {
        return sendMessage(senderId, conversationId, content, contentType, metaStr, replyId, attachmentIds, stickerItemId,
                stream, systemBroadcast, null);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Message sendTopicMessage(Long senderId, Long conversationId, String content, String contentType, String metaStr,
                                    Long replyId, List<Long> attachmentIds, Long stickerItemId, String stream, Long topicId) {
        return sendMessage(senderId, conversationId, content, contentType, metaStr, replyId, attachmentIds, stickerItemId,
                stream, false, topicId);
    }

    private Message sendMessage(Long senderId, Long conversationId, String content, String contentType,
            String metaStr, Long replyId, List<Long> attachmentIds, Long stickerItemId, String stream,
            boolean systemBroadcast, Long topicId) {
        if ("STICKER".equals(contentType) != (stickerItemId != null) || stickerItemId != null && !attachmentIds.isEmpty()) {
            throw BusinessException.badRequest("贴纸消息参数无效");
        }
        conversationService.lockChannelConversation(senderId, conversationId, true);
        conversationMapper.selectOne(new LambdaQueryWrapper<Conversation>()
                .eq(Conversation::getId, conversationId).eq(Conversation::getUserId, senderId).last("FOR UPDATE"));
        Conversation target = conversationService.requireAccess(senderId, conversationId);
        String effStream = resolveStream(target.getType(), stream);
        boolean channelBroadcast = Constants.STREAM_BROADCAST.equals(effStream);
        if (!attachmentIds.isEmpty() && !desktopEnabled && !channelBroadcast) {
            throw BusinessException.badRequest("附件功能尚未开启");
        }
        if (!systemBroadcast && Constants.CONV_CHANNEL.equals(target.getType()) && Constants.STREAM_BROADCAST.equals(effStream)) {
            channelService.requireChannelAdmin(target.getTypeId(), senderId);
            if (isBroadcastForbiddenReply(effStream, replyId)) {
                throw com.wujie.im.exception.BusinessException.badRequest("广播消息不支持引用回复");
            }
        }
        String clientMsgId = clientMessageId(metaStr);
        if (clientMsgId != null) {
            Message existing = messageMapper.findClientMessage(conversationId, senderId, clientMsgId);
            if (existing != null) return existing;
        }
        if (contentType != null && !Set.of("TEXT", "IMAGE", "FILE", "MIXED", "CODE", "AI", "STICKER", "SYSTEM").contains(contentType)) {
            throw com.wujie.im.exception.BusinessException.badRequest("不支持的消息类型");
        }
        if (stickerItemId == null && (content == null || content.isBlank())) throw com.wujie.im.exception.BusinessException.badRequest("消息不能为空");
        if ("GROUP".equals(target.getType()) && groupService.isMuted(target.getTypeId(), senderId)) {
            throw com.wujie.im.exception.BusinessException.forbidden("当前已被禁言");
        }
        if (replyId != null) requireMessageInConversation(target, replyId);
        if (topicId != null) {
            if (!Constants.STREAM_DISCUSSION.equals(effStream)) throw BusinessException.badRequest("只有讨论消息可关联广播");
            requireBroadcastTopic(target, topicId);
        }
        StickerMessages.Reference sticker = null;
        if (stickerItemId != null) {
            sticker = stickers.prepare(senderId, stickerItemId);
            var meta = JSONUtil.createObj();
            if (clientMsgId != null) meta.set("clientMsgId", clientMsgId);
            if (metaStr != null && JSONUtil.parseObj(metaStr).getBool("forwarded", false)) meta.set("forwarded", true);
            meta.set("stickerItemId", sticker.item());
            if (sticker.pack() != null) meta.set("stickerPackId", sticker.pack());
            metaStr = JSONUtil.toJsonStr(meta);
            content = sticker.description();
        }
        if (desktopEnabled && "GROUP".equals(target.getType())) desktopWorkflow.validateMentions(target, senderId, metaStr);
        boolean channelDiscussion = Constants.CONV_CHANNEL.equals(target.getType()) && Constants.STREAM_DISCUSSION.equals(effStream);
        if (channelDiscussion && metaStr != null && JSONUtil.parseObj(metaStr).getBool("atAll", false)) {
            channelService.requireChannelAdmin(target.getTypeId(), senderId);
        }
        if (contentType == null || "TEXT".equals(contentType)) content = sensitiveWordFilter.filter(content);
        Message msg = new Message();
        msg.setConversationId(conversationId);
        msg.setSenderId(senderId);
        msg.setContent(content);
        msg.setContentType(contentType != null ? contentType : "TEXT");
        msg.setMeta(metaStr);
        msg.setStatus("SENT");
        msg.setReplyId(replyId);
        msg.setBroadcastTopicId(topicId);
        msg.setRecall(0);
        msg.setStream(effStream);
        messageMapper.insert(msg);
        if (sticker != null) stickers.attach(senderId, msg.getId(), 0, sticker);
        if (desktopEnabled || !attachmentIds.isEmpty()) {
            attachments.attach(msg, attachmentIds);
            if (!attachmentIds.isEmpty()) setManagedAttachmentMeta(msg);
        }
        if (desktopEnabled) {
            attachments.index(msg);
            if ("GROUP".equals(target.getType()) || channelDiscussion) desktopWorkflow.recordMentions(target, msg);
        }

        // 更新会话最后一条消息
        Conversation conv = conversationMapper.selectById(conversationId);
        if (conv != null) {
            if (conv.getVisibility() == Conversation.Visibility.DELETED) conv.setVisibility(Conversation.Visibility.OPEN);
            conv.setLastMessageId(msg.getId());
            conv.setLastMessageContent(extractPreviewContent(content));
            conv.setLastMessageTime(msg.getCreateTime());
            conversationMapper.updateById(conv);

            // 清零发送者的未读数
            if (!"SELF".equals(target.getType())) markAsRead(senderId, conversationId, msg.getId(), effStream);

            // 处理推送 (通过事件解耦)
            if (growthEnabled()) enqueueRobotReplies(conv, msg, senderId);
            eventPublisher.publishEvent(new MessageSentEvent(this, msg, conv, senderId));
        }

        return msg;
    }

    public void setManagedAttachmentMeta(Message message) {
        JSONObject meta;
        try { meta = JSONUtil.parseObj(Objects.toString(message.getMeta(), "{}")); }
        catch (RuntimeException ignored) { meta = JSONUtil.createObj(); }
        meta.set("managedAttachments", attachments.managed(message.getId()).stream().map(asset -> Map.of(
                "id", Long.toString(asset.id()), "kind", asset.kind(), "name", asset.name(), "size", asset.size())).toList());
        message.setMeta(JSONUtil.toJsonStr(meta));
        messageMapper.updateById(message);
    }

    public List<Message> getMessagesByIds(List<Long> ids, long historyCutoff) {
        if (ids.isEmpty()) return List.of();
        List<Message> found = messageMapper.selectBatchIds(ids).stream().sorted(Comparator.comparing(Message::getId)).toList();
        fillReplyContent(found, historyCutoff);
        return found;
    }

    @Async
    public void pushMessageToConversationAsync(Conversation conv, Message msg, Long excludeUserId) {
        pushMessageToConversation(conv, msg, excludeUserId);
    }

    private boolean growthEnabled() { return growthSettings != null && growthSettings.enabled(); }

    private void enqueueRobotReplies(Conversation conversation, Message message, long sender) {
        if (hasStickerContent(message) || "AI".equals(message.getContentType())) return;
        if ("SINGLE".equals(conversation.getType())) {
            var recipient = userMapper.selectById(conversation.getTypeId());
            if (recipient != null && "ROBOT".equals(recipient.getRole())) {
                enqueueRobotReply("PRIVATE_CHAT", message.getId(), recipient.getId(), 0, true,
                        message.getId() + ":" + recipient.getId());
            }
        } else if ("GROUP".equals(conversation.getType())) {
            var members = groupMemberMapper.selectList(new LambdaQueryWrapper<GroupMember>().eq(GroupMember::getGroupId, conversation.getTypeId()));
            for (var member : members) {
                if (member.getUserId() == sender) continue;
                var account = userMapper.selectById(member.getUserId());
                if (account != null && "ROBOT".equals(account.getRole())) {
                    enqueueRobotReply("GROUP_CHAT", message.getId(), account.getId(), conversation.getTypeId(),
                            isUserMentioned(message, account.getId()), message.getId() + ":" + account.getId());
                }
            }
        } else if (Constants.CONV_CHANNEL.equals(conversation.getType())) {
            var members = channelService.getMembers(conversation.getTypeId());
            for (var member : members) {
                if (member.getUserId() == sender) continue;
                var account = userMapper.selectById(member.getUserId());
                if (account != null && "ROBOT".equals(account.getRole())) {
                    enqueueRobotReply("CHANNEL_DISCUSSION", message.getId(), account.getId(), conversation.getTypeId(),
                            isUserMentioned(message, account.getId()), message.getId() + ":" + account.getId());
                }
            }
        }
    }

    public void enqueueRobotReply(String kind, long source, long robot, long group, boolean mentioned, String requestKey) {
        growthOutbox.add("AI_MESSAGE_REQUESTED", kind + ":" + requestKey,
                Map.of("kind", kind, "source", source, "robot", robot, "group", group, "mentioned", mentioned, "requestKey", requestKey));
    }

    private boolean hasStickerContent(Message message) {
        return "STICKER".equals(message.getContentType()) || message.getMeta() != null && message.getMeta().contains("\"stickerOrdinal\"");
    }

    static String resolveStream(String conversationType, String requested) {
        if (!Constants.CONV_CHANNEL.equals(conversationType)) return Constants.STREAM_DEFAULT;
        if (Constants.STREAM_BROADCAST.equals(requested) || Constants.STREAM_DISCUSSION.equals(requested)) return requested;
        return Constants.STREAM_DISCUSSION;
    }

    static boolean isBroadcastForbiddenReply(String stream, Long replyId) {
        return Constants.STREAM_BROADCAST.equals(stream) && replyId != null;
    }

    /** 频道系统广播：以频道主身份落库并推送，绕过「仅 ADMIN 可广播」校验，仅供频道成员变动等系统事件使用。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Message sendChannelSystemBroadcast(Long channelId, String content) {
        var channel = channelService.lockActive(channelId);
        var ownerConv = channelService.getOrCreateChannelConversationLocked(channel.getOwnerId(), channelId);
        return sendMessage(channel.getOwnerId(), ownerConv.getId(), content, "SYSTEM", null, null, List.of(), null,
                Constants.STREAM_BROADCAST, true);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Message editBroadcastMessage(Long operatorId, Long messageId, String content) {
        if (content == null || content.isBlank()) throw BusinessException.badRequest("内容不能为空");
        Message msg = messageMapper.selectById(messageId);
        if (msg == null) throw BusinessException.badRequest("消息不存在");
        if (!"TEXT".equals(msg.getContentType())) throw BusinessException.badRequest("仅文本消息支持编辑");
        Conversation source = conversationMapper.selectById(msg.getConversationId());
        if (source == null || !Constants.CONV_CHANNEL.equals(source.getType())
                || !Constants.STREAM_BROADCAST.equals(msg.getStream())) {
            throw BusinessException.badRequest("仅频道广播消息支持编辑");
        }
        channelService.lockAvailable(source.getTypeId());
        channelService.requireChannelAdmin(source.getTypeId(), operatorId);
        content = sensitiveWordFilter.filter(content);
        msg.setContent(content);
        msg.setEdited(1);
        msg.setEditedAt(LocalDateTime.now());
        messageMapper.updateById(msg);
        conversationMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<Conversation>()
                .eq(Conversation::getLastMessageId, messageId)
                .set(Conversation::getLastMessageContent, extractPreviewContent(content)));
        String pushJson = JSONUtil.toJsonStr(Map.of(
                "type", "message_edit",
                "data", Map.of(
                        "messageId", messageId,
                        "conversationId", msg.getConversationId(),
                        "channelId", source.getTypeId(),
                        "content", content,
                        "editedAt", msg.getEditedAt().toString())));
        for (com.wujie.im.entity.ChannelMember m : channelService.getMembers(source.getTypeId())) {
            wsHandler.sendToUser(m.getUserId(), pushJson);
        }
        return msg;
    }

    static boolean isSystemContentType(String contentType) {
        return Constants.CONTENT_SYSTEM.equalsIgnoreCase(contentType);
    }

    static String resolvePushSenderName(Message msg, java.util.function.Supplier<String> nameLookup) {
        if (msg == null || isSystemContentType(msg.getContentType())) return null;
        return nameLookup.get();
    }

    private void pushMessageToConversation(Conversation conv, Message msg, Long excludeUserId) {
        if (conv == null) return;
        if ("SELF".equals(conv.getType())) {
            pushVisibleMessage(conv, msg);
            return;
        }

        // 获取发送者名称用于通知（系统消息不归属成员，不填充成员昵称）
        String senderName = resolvePushSenderName(msg, () -> {
            User senderUser = userMapper.selectById(msg.getSenderId());
            if (senderUser == null) return null;
            String name = senderUser.getUsername();
            UserProfile profile = userProfileMapper.selectOne(
                    new LambdaQueryWrapper<UserProfile>().eq(UserProfile::getUserId, senderUser.getId())
            );
            if (profile != null && profile.getNickname() != null) {
                name = profile.getNickname();
            }
            return name;
        });

        if ("SINGLE".equals(conv.getType())) {
            Long otherUserId = conv.getTypeId();
            if (!otherUserId.equals(excludeUserId)) {
                Conversation otherConv = conversationService.getOrCreateSingleConversation(otherUserId, excludeUserId);
                Message pushMsg = createPushMessage(msg, otherConv.getId(), senderName);
                receiveMessage(otherConv, pushMsg);

                // 检测是否为机器人
                User otherUser = userMapper.selectById(otherUserId);
                if (!growthEnabled() && otherUser != null && "ROBOT".equals(otherUser.getRole()) && !hasStickerContent(msg)) {
                    robotMessageHandler.handlePrivateChat(otherUserId, excludeUserId, msg.getContent());
                }
            }
            msg.setSenderName(senderName);
            pushVisibleMessage(conv, msg);
        } else if ("GROUP".equals(conv.getType())) {
            List<GroupMember> members = groupMemberMapper.selectList(
                    new LambdaQueryWrapper<GroupMember>().eq(GroupMember::getGroupId, conv.getTypeId())
            );
            for (GroupMember m : members) {
                Conversation memberConv = conversationService.getOrCreateGroupConversation(m.getUserId(), conv.getTypeId());
                Message pushMsg = createPushMessage(msg, memberConv.getId(), senderName);

                if (!m.getUserId().equals(excludeUserId)) {
                    if (receiveMessage(memberConv, pushMsg)) checkAndPushMention(m.getUserId(), pushMsg, senderName);
                } else {
                    pushVisibleMessage(memberConv, pushMsg);
                }
            }

            // 余额模式通过消息事务中的待办启动机器人。
            if (growthEnabled()) return;
            for (GroupMember m : members) {
                if (m.getUserId().equals(excludeUserId)) continue;
                User memberUser = userMapper.selectById(m.getUserId());
                if (memberUser != null && "ROBOT".equals(memberUser.getRole()) && !hasStickerContent(msg)) {
                    boolean isMentioned = isUserMentioned(msg, m.getUserId());
                    robotMessageHandler.handleGroupChat(m.getUserId(), conv.getTypeId(), excludeUserId, msg.getContent(), isMentioned);
                }
            }
        } else if (Constants.CONV_CHANNEL.equals(conv.getType())) {
            deliverChannelMessage(conv.getTypeId(), msg, senderName, excludeUserId);
        }
    }

    private record ChannelDelivery(Conversation conversation, Message message) {}

    private void deliverChannelMessage(Long channelId, Message message, String senderName, Long senderId) {
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        List<ChannelDelivery> deliveries;
        try {
            deliveries = transaction.execute(status -> {
                channelService.lockAvailable(channelId);
                if (message.getReplyId() != null) fillReplyContent(List.of(message), 0);
                List<ChannelDelivery> pending = new ArrayList<>();
                for (ChannelMember member : channelService.getMembers(channelId)) {
                    Conversation target = channelService.getOrCreateChannelConversationLocked(member.getUserId(), channelId);
                    Message payload = createPushMessage(message, target.getId(), senderName);
                    if (Constants.STREAM_BROADCAST.equals(message.getStream()) && !member.getUserId().equals(senderId)
                            && conversationMapper.recordIncomingMessage(target.getId(), payload.getId(),
                               extractPreviewContent(payload.getContent()), payload.getCreateTime()) == 0) continue;
                    pending.add(new ChannelDelivery(target, payload));
                }
                return pending;
            });
        } catch (BusinessException e) {
            if (ChannelService.isGovernanceDenial(e)) return;
            throw e;
        }
        for (ChannelDelivery delivery : Objects.requireNonNull(deliveries)) {
            Long userId = delivery.conversation().getUserId();
            if (channelService.getMemberRole(channelId, userId) == null) continue;
            pushVisibleMessage(delivery.conversation(), delivery.message());
            if (desktopEnabled && Constants.STREAM_DISCUSSION.equals(message.getStream()) && !userId.equals(senderId)) {
                checkAndPushMention(userId, delivery.message(), senderName, channelId);
            }
            if (!growthEnabled() && !userId.equals(senderId) && !hasStickerContent(message)) {
                User user = userMapper.selectById(userId);
                if (user != null && "ROBOT".equals(user.getRole()) && !"AI".equals(message.getContentType())) {
                    robotMessageHandler.handleChannelDiscussion(userId, channelId, senderId, message.getContent(), isUserMentioned(message, userId));
                }
            }
        }
    }

    private boolean receiveMessage(Conversation target, Message message) {
        if (conversationMapper.recordIncomingMessage(target.getId(), message.getId(),
                extractPreviewContent(message.getContent()), message.getCreateTime()) == 0) return false;
        pushVisibleMessage(target, message);
        return true;
    }

    private void pushVisibleMessage(Conversation target, Message message) {
        Conversation current = conversationMapper.selectById(target.getId());
        if (current != null && message.getId() > current.historyCutoff()) {
            if (Constants.CONV_CHANNEL.equals(current.getType()) && message.getReplyId() != null
                    && message.getReplyId() <= current.historyCutoff()) {
                message.setReplyContent(null);
            }
            wsHandler.sendToUser(target.getUserId(), "message", message);
        }
    }

    private Message createPushMessage(Message msg, Long conversationId, String senderName) {
        Message pushMsg = new Message();
        pushMsg.setId(msg.getId());
        pushMsg.setConversationId(conversationId);
        pushMsg.setSenderId(msg.getSenderId());
        pushMsg.setSenderName(senderName);
        pushMsg.setContent(msg.getContent());
        pushMsg.setContentType(msg.getContentType());
        pushMsg.setMeta(msg.getMeta());
        pushMsg.setStatus(msg.getStatus());
        pushMsg.setReplyId(msg.getReplyId());
        pushMsg.setBroadcastTopicId(msg.getBroadcastTopicId());
        pushMsg.setReplyContent(msg.getReplyContent());
        pushMsg.setCreateTime(msg.getCreateTime());
        pushMsg.setRecall(msg.getRecall());
        pushMsg.setStream(msg.getStream());
        return pushMsg;
    }

    private boolean isUserMentioned(Message msg, Long userId) {
        if (msg.getMeta() == null) return false;
        try {
            JSONObject meta = JSONUtil.parseObj(msg.getMeta());
            if (meta.getBool("atAll", false)) return true;
            List<Long> atUserIds = JSONUtil.toList(meta.getJSONArray("atUserIds"), Long.class);
            return atUserIds != null && atUserIds.contains(userId);
        } catch (Exception ignored) {
            return false;
        }
    }

    private void checkAndPushMention(Long targetUserId, Message msg, String senderName) {
        checkAndPushMention(targetUserId, msg, senderName, null);
    }

    private void checkAndPushMention(Long targetUserId, Message msg, String senderName, Long channelId) {
        if (isUserMentioned(msg, targetUserId)) {
            Map<String, Object> data = new HashMap<>();
            data.put("messageId", msg.getId());
            data.put("conversationId", msg.getConversationId());
            data.put("senderName", senderName != null ? senderName : "有人");
            if (channelId != null) data.put("channelId", channelId);
            else data.put("content", msg.getContent());
            wsHandler.sendToUser(targetUserId, "mention", data);
        }
    }

    public List<Message> getVisibleHistory(Conversation conversation, Long beforeId, int limit) {
        return getVisibleHistory(conversation, sourceConversationIds(conversation), beforeId, limit, null);
    }

    public List<Message> getVisibleHistory(Conversation conversation, Long beforeId, int limit, String stream) {
        return getVisibleHistory(conversation, sourceConversationIds(conversation), beforeId, limit, stream);
    }

    public List<Message> getVisibleTopic(Conversation conversation, Long topicId, Long beforeId, int limit) {
        requireBroadcastTopic(conversation, topicId);
        var query = new LambdaQueryWrapper<Message>()
                .in(Message::getConversationId, sourceConversationIds(conversation))
                .eq(Message::getBroadcastTopicId, topicId)
                .eq(Message::getStream, Constants.STREAM_DISCUSSION)
                .eq(Message::getRecall, 0)
                .gt(Message::getId, conversation.historyCutoff())
                .lt(beforeId != null, Message::getId, beforeId)
                .orderByDesc(Message::getId).last("LIMIT " + limit);
        List<Message> rows = messageMapper.selectList(query);
        Collections.reverse(rows);
        fillReplyContent(rows, conversation.historyCutoff());
        return rows;
    }

    private void requireBroadcastTopic(Conversation conversation, Long topicId) {
        if (!Constants.CONV_CHANNEL.equals(conversation.getType())) throw BusinessException.badRequest("只有频道支持广播讨论");
        Message topic = requireMessageInConversation(conversation, topicId);
        if (!Constants.STREAM_BROADCAST.equals(topic.getStream()) || Integer.valueOf(1).equals(topic.getRecall())) {
            throw BusinessException.forbidden("原广播不可查看");
        }
    }

    public List<Message> getVisibleHistory(Conversation conversation, List<Long> sources, Long beforeId, int limit) {
        return getVisibleHistory(conversation, sources, beforeId, limit, null);
    }

    public List<Message> getVisibleHistory(Conversation conversation, List<Long> sources, Long beforeId, int limit, String stream) {
        List<Message> messages = loadHistory(sources, conversation.historyCutoff(), beforeId, limit, stream);
        if (!messages.isEmpty()) {
            if (Constants.CONV_CHANNEL.equals(conversation.getType())) {
                var reactionsByMessage = reactionService.aggregateByMessage(messages.stream().map(Message::getId).toList());
                for (Message m : messages) m.setReactions(reactionsByMessage.get(m.getId()));
                if (Constants.STREAM_BROADCAST.equals(stream)) {
                    Map<Long, Integer> counts = new HashMap<>();
                    for (var row : messageMapper.selectBroadcastReadCounts(conversation.getTypeId(),
                            messages.get(0).getId(), messages.get(messages.size() - 1).getId())) {
                        counts.put(row.getMessageId(), row.getReadCount());
                    }
                    for (Message m : messages) {
                        if (!isSystemContentType(m.getContentType())) {
                            m.setReadCount(counts.getOrDefault(m.getId(), 0));
                        }
                    }
                }
            } else if ("SINGLE".equals(conversation.getType())) {
                applyPeerReadStatus(conversation, messages);
            }
        }
        return messages;
    }

    // 消息表不持久化已读状态，历史返回时按对方已读水位推导，否则刷新后会回退为 SENT
    private void applyPeerReadStatus(Conversation conversation, List<Message> messages) {
        Conversation peerRow = conversationService.findSingleConversation(conversation.getTypeId(), conversation.getUserId());
        if (peerRow == null) return;
        MessageRead peerRead = messageReadMapper.selectOne(new LambdaQueryWrapper<MessageRead>()
                .eq(MessageRead::getUserId, conversation.getTypeId())
                .eq(MessageRead::getConversationId, peerRow.getId())
                .eq(MessageRead::getStream, Constants.STREAM_DEFAULT));
        if (peerRead == null || peerRead.getLastReadId() == null) return;
        long watermark = peerRead.getLastReadId();
        for (Message m : messages) {
            if (conversation.getUserId().equals(m.getSenderId()) && m.getId() <= watermark) m.setStatus("READ");
        }
    }

    private List<Message> loadHistory(List<Long> sources, long cutoff, Long beforeId, int limit) {
        return loadHistory(sources, cutoff, beforeId, limit, null);
    }

    private List<Message> loadHistory(List<Long> sources, long cutoff, Long beforeId, int limit, String stream) {
        if (sources.isEmpty()) return List.of();
        var query = new LambdaQueryWrapper<Message>()
                .in(Message::getConversationId, sources)
                .gt(Message::getId, cutoff)
                .lt(beforeId != null, Message::getId, beforeId)
                .eq(Message::getRecall, 0)
                .eq(stream != null && !stream.isBlank(), Message::getStream, stream)
                .orderByDesc(Message::getId).last("LIMIT " + limit);
        List<Message> messages = messageMapper.selectList(query);
        Collections.reverse(messages);
        fillReplyContent(messages, cutoff);
        return messages;
    }

    public List<Message> getMessages(Long conversationId, Long beforeId, int limit) {
        return loadHistory(List.of(conversationId), 0, beforeId, limit);
    }

    public List<Message> searchMessages(Long conversationId, String keyword) {
        Conversation conv = conversationMapper.selectById(conversationId);
        if (conv == null || keyword == null || keyword.isBlank()) return List.of();
        var sources = sourceConversationIds(conv);
        if (sources.isEmpty()) return List.of();
        return messageMapper.selectList(new LambdaQueryWrapper<Message>()
                .in(Message::getConversationId, sources).like(Message::getContent, keyword)
                .gt(Message::getId, conv.historyCutoff())
                .eq(Message::getRecall, 0).orderByDesc(Message::getId).last("LIMIT 100"));
    }

    private List<Long> sourceConversationIds(Conversation conv) {
        if ("GROUP".equals(conv.getType())) {
            return conversationMapper.selectList(new LambdaQueryWrapper<Conversation>()
                    .eq(Conversation::getType, "GROUP").eq(Conversation::getTypeId, conv.getTypeId()))
                    .stream().map(Conversation::getId).toList();
        }
        if (Constants.CONV_CHANNEL.equals(conv.getType())) {
            return conversationMapper.selectList(new LambdaQueryWrapper<Conversation>()
                    .eq(Conversation::getType, Constants.CONV_CHANNEL).eq(Conversation::getTypeId, conv.getTypeId()))
                    .stream().map(Conversation::getId).toList();
        }
        List<Long> ids = new ArrayList<>();
        ids.add(conv.getId());
        if ("SINGLE".equals(conv.getType())) {
            Conversation peer = conversationService.findSingleConversation(conv.getTypeId(), conv.getUserId());
            if (peer != null) ids.add(peer.getId());
        }
        return ids;
    }

    public Map<String, Object> getConversationReadStatus(Long conversationId, Long userId) {
        MessageRead read = messageReadMapper.selectOne(
                new LambdaQueryWrapper<MessageRead>()
                        .eq(MessageRead::getUserId, userId)
                        .eq(MessageRead::getConversationId, conversationId)
                        .eq(MessageRead::getStream, Constants.STREAM_DEFAULT)
        );
        Map<String, Object> result = new HashMap<>();
        result.put("lastReadId", read != null ? read.getLastReadId() : 0);
        result.put("lastReadTime", read != null ? read.getUpdateTime() : null);
        return result;
    }

    static String clientMessageId(String meta) {
        if (meta == null || meta.isBlank()) return null;
        try {
            String id = JSONUtil.parseObj(meta).getStr("clientMsgId");
            if (id != null && (id.isBlank() || id.length() > 128)) {
                throw com.wujie.im.exception.BusinessException.badRequest("消息标识无效");
            }
            return id;
        } catch (com.wujie.im.exception.BusinessException e) { throw e; }
        catch (Exception e) { throw com.wujie.im.exception.BusinessException.badRequest("消息元数据格式错误"); }
    }

    public Message requireMessageInConversation(Conversation target, Long messageId) {
        if (messageId == null || messageId <= target.historyCutoff()) {
            throw com.wujie.im.exception.BusinessException.forbidden("消息已不可查看");
        }
        Message message = messageMapper.selectById(messageId);
        Conversation source = message == null ? null : conversationMapper.selectById(message.getConversationId());
        boolean same = source != null && target.getType().equals(source.getType()) && (
                "SELF".equals(target.getType()) ? target.getId().equals(source.getId()) :
                "GROUP".equals(target.getType()) || Constants.CONV_CHANNEL.equals(target.getType())
                        ? target.getTypeId().equals(source.getTypeId()) :
                (target.getUserId().equals(source.getUserId()) && target.getTypeId().equals(source.getTypeId())) ||
                (target.getUserId().equals(source.getTypeId()) && target.getTypeId().equals(source.getUserId())));
        if (!same) throw com.wujie.im.exception.BusinessException.forbidden("消息不属于当前会话");
        return message;
    }

    public List<com.wujie.im.dto.ReadWatermark> getGroupReadWatermarks(Long userId, Long conversationId) {
        Conversation conv = conversationService.requireAccess(userId, conversationId);
        if (!"GROUP".equals(conv.getType())) throw BusinessException.badRequest("仅群聊支持已读回执");
        return messageMapper.selectGroupReadWatermarks(conv.getTypeId());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void markAsRead(Long userId, Long conversationId, Long messageId) {
        markAsRead(userId, conversationId, messageId, null);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void markAsRead(Long userId, Long conversationId, Long messageId, String stream) {
        // Serialize read cursor updates for the same user's conversation.
        conversationService.lockChannelConversation(userId, conversationId, false);
        conversationMapper.selectOne(new LambdaQueryWrapper<Conversation>()
                .eq(Conversation::getId, conversationId).eq(Conversation::getUserId, userId).last("FOR UPDATE"));
        Conversation target = conversationService.requireAccess(userId, conversationId);
        String effStream = Constants.CONV_CHANNEL.equals(target.getType()) && (stream == null || stream.isBlank())
                ? Constants.STREAM_BROADCAST : resolveStream(target.getType(), stream);
        Message readMessage = requireMessageInConversation(target, messageId);
        if (Constants.CONV_CHANNEL.equals(target.getType()) && !effStream.equals(readMessage.getStream())) {
            throw BusinessException.badRequest("消息不属于该消息流");
        }
        MessageRead read = messageReadMapper.selectOne(
                new LambdaQueryWrapper<MessageRead>()
                        .eq(MessageRead::getUserId, userId)
                        .eq(MessageRead::getConversationId, conversationId)
                        .eq(MessageRead::getStream, effStream)
        );
        if (read == null) {
            read = new MessageRead();
            read.setUserId(userId);
            read.setConversationId(conversationId);
            read.setStream(effStream);
            read.setLastReadId(messageId);
            messageReadMapper.insert(read);
        } else {
            if (read.getLastReadId() != null && read.getLastReadId() >= messageId) return;
            read.setLastReadId(messageId);
            messageReadMapper.updateById(read);
        }
        if (Constants.STREAM_DISCUSSION.equals(effStream)) return;
        Conversation conv = conversationMapper.selectOne(
                new LambdaQueryWrapper<Conversation>()
                        .eq(Conversation::getId, conversationId)
                        .eq(Conversation::getUserId, userId)
        );
        if (conv != null) {
            conv.setUnreadCount(messageMapper.countUnread(conversationId));
            conversationMapper.updateById(conv);
        }
        Message msg = messageMapper.selectById(messageId);
        if (msg != null && Constants.STREAM_DEFAULT.equals(effStream)) {
            // SINGLE 会话中推进自己水位也覆盖了对端更早的消息，回执必须通知对端；
            // payload 的 conversationId 用对端的会话行 id，前端按当前会话 id 匹配
            Long notifyUser = msg.getSenderId();
            Long notifyConversationId = msg.getConversationId();
            if ("SINGLE".equals(target.getType())) {
                Conversation peerRow = conversationService.findSingleConversation(target.getTypeId(), userId);
                if (peerRow != null) {
                    notifyUser = target.getTypeId();
                    notifyConversationId = peerRow.getId();
                }
            }
            Map<String, Object> pushData = new HashMap<>();
            pushData.put("type", "message_read");
            pushData.put("data", Map.of(
                    "messageId", messageId,
                    "conversationId", notifyConversationId,
                    "readBy", userId
            ));
            wsHandler.sendToUser(notifyUser, JSONUtil.toJsonStr(pushData));
        }
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void recallMessage(Long userId, Long messageId) {
        Message msg = messageMapper.selectById(messageId);
        if (msg == null) throw new RuntimeException("消息不存在");

        Conversation conv = conversationMapper.selectById(msg.getConversationId());
        Channel channel = conv != null && Constants.CONV_CHANNEL.equals(conv.getType()) ? channelService.lockAvailable(conv.getTypeId()) : null;
        boolean canRecall = false;
        if (conv != null && Constants.CONV_CHANNEL.equals(conv.getType()) && Constants.STREAM_BROADCAST.equals(msg.getStream())) {
            channelService.requireChannelAdmin(conv.getTypeId(), userId);
            canRecall = true;
        } else if (msg.getSenderId().equals(userId)) {
            if (conv != null && Constants.CONV_CHANNEL.equals(conv.getType())) {
                channelService.requireChannelMember(conv.getTypeId(), userId);
            }
            if (msg.getCreateTime().plusMinutes(2).isAfter(LocalDateTime.now())) {
                canRecall = true;
            } else {
                throw new RuntimeException("消息发送已超过2分钟，无法撤回");
            }
        } else {
            if (conv != null && "GROUP".equals(conv.getType())) {
                GroupMember member = groupMemberMapper.selectOne(
                        new LambdaQueryWrapper<GroupMember>()
                                .eq(GroupMember::getGroupId, conv.getTypeId())
                                .eq(GroupMember::getUserId, userId)
                );
                if (member != null && ("OWNER".equals(member.getRole()) || "ADMIN".equals(member.getRole()))) {
                    canRecall = true;
                }
            } else if (conv != null && Constants.CONV_CHANNEL.equals(conv.getType())) {
                com.wujie.im.entity.ChannelMember member = channelService.getMemberRole(conv.getTypeId(), userId);
                if (member != null && ChannelService.canBroadcast(member)) canRecall = true;
            }
        }

        if (!canRecall) throw new RuntimeException("无权撤回该消息");

        msg.setRecall(1);
        msg.setStatus("RECALLED");
        msg.setContent("消息已撤回");
        messageMapper.updateById(msg);
        if (channel != null) channelService.clearPinForRecall(channel, messageId);

        if (conv != null) {
            String pushJson = JSONUtil.toJsonStr(Map.of(
                    "type", "message_recalled",
                    "data", Map.of("messageId", messageId, "conversationId", msg.getConversationId())
            ));
            if ("SINGLE".equals(conv.getType())) {
                if (!conv.getTypeId().equals(userId)) wsHandler.sendToUser(conv.getTypeId(), pushJson);
            } else if ("GROUP".equals(conv.getType())) {
                List<GroupMember> members = groupMemberMapper.selectList(
                        new LambdaQueryWrapper<GroupMember>().eq(GroupMember::getGroupId, conv.getTypeId())
                );
                for (GroupMember m : members) {
                    if (!m.getUserId().equals(userId)) {
                        wsHandler.sendToUser(m.getUserId(), pushJson);
                    }
                }
            } else if (Constants.CONV_CHANNEL.equals(conv.getType())) {
                String channelRecallJson = JSONUtil.toJsonStr(Map.of(
                        "type", "message_recalled",
                        "data", Map.of("messageId", messageId, "conversationId", msg.getConversationId(),
                                "channelId", conv.getTypeId())
                ));
                for (com.wujie.im.entity.ChannelMember m : channelService.getMembers(conv.getTypeId())) {
                    if (!m.getUserId().equals(userId)) {
                        wsHandler.sendToUser(m.getUserId(), channelRecallJson);
                    }
                }
            }
        }
        // 发起者本人的推送与其他成员同结构（带 conversationId，频道消息带 channelId），前端各 store 统一按对象消费
        Map<String, Object> selfData = new HashMap<>();
        selfData.put("messageId", messageId);
        selfData.put("conversationId", msg.getConversationId());
        if (conv != null && Constants.CONV_CHANNEL.equals(conv.getType())) {
            selfData.put("channelId", conv.getTypeId());
        }
        wsHandler.sendToUser(userId, JSONUtil.toJsonStr(Map.of("type", "message_recalled", "data", selfData)));
    }

    private void fillReplyContent(List<Message> msgs, long historyCutoff) {
        List<Long> replyIds = msgs.stream()
                .map(Message::getReplyId)
                .filter(id -> id != null && id > historyCutoff)
                .distinct()
                .toList();
        if (replyIds.isEmpty()) return;

        List<Message> replyMsgs = messageMapper.selectBatchIds(replyIds);
        Map<Long, String> replyContentMap = new HashMap<>();
        for (Message rm : replyMsgs) {
            replyContentMap.put(rm.getId(), truncateForReply(rm.getContent()));
        }
        for (Message msg : msgs) {
            if (msg.getReplyId() != null) {
                msg.setReplyContent(replyContentMap.get(msg.getReplyId()));
            }
        }
    }

    private String truncateForReply(String content) {
        if (content == null) return null;
        if (content.startsWith("[")) {
            try {
                cn.hutool.json.JSONArray arr = JSONUtil.parseArray(content);
                for (Object item : arr) {
                    if (item instanceof cn.hutool.json.JSONObject obj) {
                        if ("text".equals(obj.getStr("type"))) {
                            String text = obj.getStr("content");
                            return text != null && text.length() > 50 ? text.substring(0, 50) + "..." : text;
                        }
                    }
                }
                return "[图片消息]";
            } catch (Exception ignored) { /* ignored */ }
        }
        return content.length() > 50 ? content.substring(0, 50) + "..." : content;
    }

    private String extractPreviewContent(String content) {
        if (content == null) return null;
        if (content.startsWith("[")) {
            try {
                cn.hutool.json.JSONArray arr = JSONUtil.parseArray(content);
                for (Object item : arr) {
                    if (item instanceof cn.hutool.json.JSONObject) {
                        cn.hutool.json.JSONObject obj = (cn.hutool.json.JSONObject) item;
                        if ("text".equals(obj.getStr("type"))) {
                            String text = obj.getStr("content");
                            return text != null && text.length() > 50 ? text.substring(0, 50) : text;
                        }
                    }
                }
                return "[图片消息]";
            } catch (Exception e) { /* ignored */ }
        }
        return content.length() > 50 ? content.substring(0, 50) : content;
    }
}
