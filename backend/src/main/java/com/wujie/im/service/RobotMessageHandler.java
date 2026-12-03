package com.wujie.im.service;

import com.wujie.im.entity.*;
import com.wujie.im.service.ai.AiService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

@Slf4j
@Service
public class RobotMessageHandler {

    @Autowired
    private RobotService robotService;
    @Autowired
    private AiService aiService;
    @Autowired
    private com.wujie.im.service.ai.StreamingAiService streamingAiService;
    @Autowired
    private com.wujie.im.websocket.WsHandler wsHandler;
    @Autowired
    private MessageService messageService;
    @Autowired
    private ConversationService conversationService;

    @Async
    public void handlePrivateChat(Long robotVirtualUserId, Long senderId, String content) {
        try {
            Robot robot = robotService.getRobotByVirtualUserId(robotVirtualUserId);
            if (robot == null || !"ACTIVE".equals(robot.getStatus())) return;

            Conversation robotConv = conversationService.getOrCreateSingleConversation(robotVirtualUserId, senderId);
            String streamId = java.util.UUID.randomUUID().toString();
            Conversation recipient = conversationService.getOrCreateSingleConversation(senderId, robotVirtualUserId);
            String reply = robotService.matchRule(robot.getId(), content);
            if (reply == null) {
                AiConfig config = robotService.getAiConfig(robot.getId());
                if (config == null) reply = "机器人尚未配置模型。";
                else {
                    try {
                        java.util.List<Message> previous = messageService.getVisibleHistory(recipient, List.of(robotConv.getId(), recipient.getId()), null,
                                Math.max(1, Math.min(robot.getContextSize() == null ? 20 : robot.getContextSize(), 50)));
                        if (!previous.isEmpty() && senderId.equals(previous.get(previous.size() - 1).getSenderId())
                                && content.equals(previous.get(previous.size() - 1).getContent())) previous.remove(previous.size() - 1);
                        java.util.List<String> history = previous.stream().map(m ->
                                (robotVirtualUserId.equals(m.getSenderId()) ? "assistant:" : "user:") + m.getContent()).toList();
                        reply = streamingAiService.chat(senderId, streamId, config, history, content, chunk ->
                            wsHandler.sendToUser(senderId, "ai_delta", java.util.Map.of("streamId", streamId,
                                "conversationId", recipient.getId(), "senderId", robotVirtualUserId, "senderName", robot.getName(), "content", chunk)));
                    } catch (Exception e) { reply = e instanceof com.wujie.im.exception.BusinessException ? e.getMessage() : "AI 服务暂时不可用，请稍后重试。"; }
                }
            }
            messageService.sendMessage(robotVirtualUserId, robotConv.getId(), reply, "AI",
                    cn.hutool.json.JSONUtil.toJsonStr(java.util.Map.of("clientMsgId", streamId)));

        } catch (Exception e) {
            log.error("机器人私聊处理失败: robotVirtualUserId={}, senderId={}", robotVirtualUserId, senderId, e);
        }
    }

    @Async
    public void handleGroupChat(Long robotVirtualUserId, Long groupId, Long senderId, String content, boolean isMentioned) {
        try {
            Robot robot = robotService.getRobotByVirtualUserId(robotVirtualUserId);
            if (robot == null || !"ACTIVE".equals(robot.getStatus())) return;

            String responseMode = robot.getResponseMode();
            if ("DELAYED".equals(responseMode)) return;
            if ("MENTION".equals(responseMode) && !isMentioned) return;

            Conversation robotConv = conversationService.getOrCreateGroupConversation(robotVirtualUserId, groupId);
            String reply = generateReply(robot, robotConv.getId(), content, senderId);
            if (reply == null) return;

            messageService.sendMessage(robotVirtualUserId, robotConv.getId(), reply, "AI");
        } catch (Exception e) {
            log.error("机器人群聊处理失败: robotVirtualUserId={}, groupId={}", robotVirtualUserId, groupId, e);
        }
    }

    private String generateReply(Robot robot, Long conversationId, String content, Long requesterId) {
        String matched = robotService.matchRule(robot.getId(), content);
        if (matched != null) return matched;

        AiConfig config = robotService.getAiConfig(robot.getId());
        if (config == null) {
            log.warn("机器人未配置AI: robotId={}", robot.getId());
            return null;
        }
        
        // 获取上下文记忆（最近10条消息）
        List<Message> historyMessages = messageService.getMessages(conversationId, null, 10);
        List<String> history = new java.util.ArrayList<>();
        for (Message msg : historyMessages) {
            String role = msg.getSenderId().equals(robot.getVirtualUserId()) ? "assistant" : "user";
            history.add(role + ":" + msg.getContent());
        }

        try {
            return aiService.chatForUser(requesterId, config, history, content);
        } catch (Exception e) {
            log.error("AI对话失败: robotId={}", robot.getId(), e);
            return "抱歉，AI服务暂时不可用，请稍后重试。";
        }
    }
}
