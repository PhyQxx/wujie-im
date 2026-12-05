package com.wujie.im.service;

import com.wujie.im.entity.*;
import com.wujie.im.exception.BusinessException;
import com.wujie.im.mapper.MessageMapper;
import com.wujie.im.service.ai.AiCallBilling;
import com.wujie.im.service.ai.AiService;
import com.wujie.im.service.ai.StreamingAiService;
import com.wujie.im.service.growth.AiCreditRequests.Kind;
import com.wujie.im.websocket.WsHandler;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.nio.charset.StandardCharsets;

@Slf4j
@Service
public class RobotMessageHandler {
    @Autowired private RobotService robotService;
    @Autowired private AiService aiService;
    @Autowired private StreamingAiService streamingAiService;
    @Autowired private WsHandler wsHandler;
    @Autowired private MessageService messageService;
    @Autowired private ConversationService conversationService;
    @Autowired private MessageMapper messageMapper;
    @Autowired private RobotReplyWriter writer;
    @Autowired private ChannelService channelService;

    static boolean shouldRespond(String responseMode, boolean mentioned) {
        if ("DELAYED".equals(responseMode)) return false;
        if ("MENTION".equals(responseMode)) return mentioned;
        return true;
    }

    @Async
    public void handlePrivateChat(Long robot, Long sender, String content) {
        var context = AiCallBilling.Context.forClient(Kind.PRIVATE_CHAT, null, null, robot.toString());
        privateReply(robot, sender, content, context, null, false);
    }

    @Async
    public void handleGroupChat(Long robot, Long group, Long sender, String content, boolean mentioned) {
        var context = AiCallBilling.Context.forClient(Kind.GROUP_CHAT, null, null, robot + ":" + group);
        groupReply(robot, group, sender, content, mentioned, context);
    }

    @Async
    public void handleChannelDiscussion(Long robot, Long channelId, Long sender, String content, boolean mentioned) {
        var context = AiCallBilling.Context.forClient(Kind.CHANNEL_DISCUSSION, null, null, robot + ":" + channelId);
        channelReply(robot, channelId, sender, content, mentioned, context);
    }

    public void process(Kind kind, long source, long robot, long group, boolean mentioned, String key) {
        Message message = messageMapper.selectById(source);
        if (message == null || Integer.valueOf(1).equals(message.getRecall())) return;
        long sender = message.getSenderId();
        try {
            conversationService.requireAccess(sender, message.getConversationId());
            if (kind == Kind.GROUP_CHAT) conversationService.requireGroupMember(robot, group);
            if (kind == Kind.CHANNEL_DISCUSSION) channelService.requireChannelMember(group, robot);
        } catch (BusinessException e) {
            if (e.getCode() == 403 || e.getCode() == 404) return;
            throw e;
        }
        var context = new AiCallBilling.Context(kind, key, source, robot + ":" + group + ":" + source);
        if (kind == Kind.GROUP_CHAT) {
            groupReply(robot, group, sender, message.getContent(), mentioned, context);
        } else if (kind == Kind.CHANNEL_DISCUSSION) {
            channelReply(robot, group, sender, message.getContent(), mentioned, context);
        } else {
            boolean newQuestion = kind == Kind.PRIVATE_CHAT &&
                    List.of("TEXT", "CODE").contains(message.getContentType()) && !forwarded(message.getMeta());
            privateReply(robot, sender, message.getContent(), context, source, newQuestion);
        }
    }

    private boolean forwarded(String meta) {
        if (meta == null) return false;
        try { return cn.hutool.json.JSONUtil.parseObj(meta).getBool("forwarded", false); }
        catch (RuntimeException e) { return false; }
    }

    private void privateReply(long robotId, long sender, String input, AiCallBilling.Context context, Long source, boolean validKind) {
        Robot robot = robotService.getRobotByVirtualUserId(robotId);
        if (robot == null || !"ACTIVE".equals(robot.getStatus())) return;
        var robotConv = conversationService.getOrCreateSingleConversation(robotId, sender);
        var recipient = conversationService.getOrCreateSingleConversation(sender, robotId);
        String stream = streamId(sender, context);
        String rule = robotService.matchRule(robot.getId(), input);
        var config = rule == null ? robotService.getAiConfig(robot.getId()) : null;
        Outcome outcome;
        if (rule != null) outcome = outcome(rule);
        else if (config == null) outcome = outcome("机器人尚未配置模型。");
        else {
            var previous = messageService.getVisibleHistory(recipient, List.of(robotConv.getId(), recipient.getId()), null,
                    Math.max(1, Math.min(robot.getContextSize() == null ? 20 : robot.getContextSize(), 50)));
            List<String> history = previous.stream().filter(msg -> source == null || msg.getId() < source)
                    .filter(msg -> source != null || !Objects.equals(msg.getSenderId(), sender) || !input.equals(msg.getContent()))
                    .map(msg -> (Objects.equals(robotId, msg.getSenderId()) ? "assistant:" : "user:") + msg.getContent()).toList();
            outcome = invoke(() -> streamingAiService.chat(sender, stream, config, history, input,
                    chunk -> wsHandler.sendToUser(sender, "ai_delta", Map.of("streamId", stream, "conversationId",
                            recipient.getId(), "senderId", robotId, "senderName", robot.getName(), "content", chunk)), context));
        }
        save(robotId, robotConv.getId(), sender, stream, source, validKind, outcome);
    }

    private void groupReply(long robotId, long group, long sender, String input, boolean mentioned, AiCallBilling.Context context) {
        Robot robot = robotService.getRobotByVirtualUserId(robotId);
        if (robot == null || !"ACTIVE".equals(robot.getStatus())) return;
        if (!shouldRespond(robot.getResponseMode(), mentioned)) return;
        var conversation = conversationService.getOrCreateGroupConversation(robotId, group);
        String rule = robotService.matchRule(robot.getId(), input);
        var config = rule == null ? robotService.getAiConfig(robot.getId()) : null;
        Outcome result;
        if (rule != null) result = outcome(rule);
        else if (config == null) return;
        else {
            List<String> history = messageService.getMessages(conversation.getId(), null, 10).stream()
                    .filter(msg -> context.sourceMessage() == null || msg.getId() < context.sourceMessage())
                    .map(msg -> (Objects.equals(robotId, msg.getSenderId()) ? "assistant:" : "user:") + msg.getContent()).toList();
            result = invoke(() -> aiService.chatForUser(sender, config, history, input, context));
        }
        if (result != null && "AI_CREDIT_INSUFFICIENT".equals(result.reason())) {
            wsHandler.sendToUser(sender, "ai_credit_required", Map.of("reason", result.reason()));
            return;
        }
        save(robotId, conversation.getId(), sender, streamId(sender, context), context.sourceMessage(), false, result);
    }

    private void channelReply(long robotId, long channelId, long sender, String input, boolean mentioned, AiCallBilling.Context context) {
        try {
            sendChannelReply(robotId, channelId, sender, input, mentioned, context);
        } catch (BusinessException e) {
            if (!ChannelService.isGovernanceDenial(e)) throw e;
        }
    }

    private void sendChannelReply(long robotId, long channelId, long sender, String input, boolean mentioned, AiCallBilling.Context context) {
        Robot robot = robotService.getRobotByVirtualUserId(robotId);
        if (robot == null || !"ACTIVE".equals(robot.getStatus())) return;
        if (!shouldRespond(robot.getResponseMode(), mentioned)) return;
        var conversation = channelService.openRobotConversation(robotId, channelId);
        String rule = robotService.matchRule(robot.getId(), input);
        var config = rule == null ? robotService.getAiConfig(robot.getId()) : null;
        Outcome result;
        if (rule != null) result = outcome(rule);
        else if (config == null) return;
        else {
            List<String> history = messageService.getVisibleHistory(conversation, null, 10, com.wujie.im.common.Constants.STREAM_DISCUSSION).stream()
                    .filter(msg -> context.sourceMessage() == null || msg.getId() < context.sourceMessage())
                    .map(msg -> (Objects.equals(robotId, msg.getSenderId()) ? "assistant:" : "user:") + msg.getContent()).toList();
            result = invoke(() -> aiService.chatForUser(sender, config, history, input, context));
        }
        if (result != null && "AI_CREDIT_INSUFFICIENT".equals(result.reason())) {
            wsHandler.sendToUser(sender, "ai_credit_required", Map.of("reason", result.reason()));
            return;
        }
        save(robotId, conversation.getId(), sender, streamId(sender, context), context.sourceMessage(), false, result);
    }

    private String streamId(long sender, AiCallBilling.Context context) {
        return UUID.nameUUIDFromBytes((sender + ":" + context.kind() + ":" + context.key()).getBytes(StandardCharsets.UTF_8)).toString();
    }

    private void save(long robot, long conversation, long sender, String stream, Long source, boolean validKind, Outcome result) {
        if (result == null) return;
        writer.save(robot, conversation, sender, stream, source, result.reply(), validKind, result.reason());
    }

    private record Outcome(AiCallBilling.Response reply, String reason) {}

    private Outcome outcome(String text) { return new Outcome(new AiCallBilling.Response(text, null, false), null); }

    private Outcome invoke(java.util.function.Supplier<AiCallBilling.Response> call) {
        try { return new Outcome(call.get(), null); }
        catch (BusinessException e) {
            if ("AI_REQUEST_REPLAY".equals(e.getReason())) return null;
            return new Outcome(new AiCallBilling.Response(e.getMessage(), null, false), e.getReason());
        }
    }
}
