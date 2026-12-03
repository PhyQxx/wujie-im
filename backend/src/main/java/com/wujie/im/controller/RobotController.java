package com.wujie.im.controller;

import com.wujie.im.common.Result;
import com.wujie.im.entity.Robot;
import com.wujie.im.entity.RobotRule;
import com.wujie.im.entity.AiConfig;
import com.wujie.im.service.RobotService;
import com.wujie.im.service.ai.AiService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/robot")
public class RobotController {
    @Autowired
    private RobotService robotService;
    @Autowired
    private AiService aiService;
    @Autowired private com.wujie.im.service.ConversationService conversations;
    @Autowired private com.wujie.im.service.MessageService messages;
    @Autowired private com.wujie.im.service.RobotMessageHandler robotMessages;
    @Autowired
    private com.wujie.im.service.ai.StreamingAiService streamingAiService;
    @Autowired private com.wujie.im.service.growth.GrowthSettings growth;

    @PostMapping("/regenerate/{conversationId}")
    public Result<Void> regenerate(@PathVariable Long conversationId, jakarta.servlet.http.HttpServletRequest request) {
        Long userId = currentUserId(request);
        var conversation = conversations.requireAccess(userId, conversationId);
        if (!"SINGLE".equals(conversation.getType()) || robotService.getRobotByVirtualUserId(conversation.getTypeId()) == null) {
            return Result.error("仅支持机器人私聊重新生成");
        }
        var history = messages.getVisibleHistory(conversation, List.of(conversationId), null, 50);
        for (int i=history.size()-1;i>=0;i--) {
            var message=history.get(i);
            if (userId.equals(message.getSenderId())) {
                if (growth != null && growth.enabled()) {
                    var context = com.wujie.im.service.ai.AiCallBilling.Context.forClient(
                            com.wujie.im.service.growth.AiCreditRequests.Kind.REGENERATE,
                            request.getHeader("Idempotency-Key"), message.getId(), conversationId.toString());
                    messages.enqueueRobotReply("REGENERATE", message.getId(), conversation.getTypeId(), 0, true,
                            userId + ":" + context.key());
                } else robotMessages.handlePrivateChat(conversation.getTypeId(),userId,message.getContent());
                return Result.success();
            }
        }
        return Result.error("未找到可重新生成的问题");
    }

    @PostMapping("/stream/{streamId}/stop")
    public Result<Void> stopStream(@PathVariable String streamId, jakarta.servlet.http.HttpServletRequest request) {
        streamingAiService.stop(currentUserId(request), streamId);
        return Result.success();
    }

    @PostMapping("/create")
    public Result<Robot> createRobot(@RequestBody Map<String, Object> params,
                                     jakarta.servlet.http.HttpServletRequest request) {
        Long ownerId = currentUserId(request);
        if (ownerId == null) return Result.error("身份缺失");
        
        return Result.success(robotService.createRobot(
                (String) params.get("name"),
                (String) params.get("avatar"),
                (String) params.get("type"),
                ownerId
        ));
    }

    @GetMapping("/list")
    public Result<List<Robot>> listRobots(@RequestParam(required = false) Long ownerId,
                                          jakarta.servlet.http.HttpServletRequest request) {
        ownerId = currentUserId(request);
        if (ownerId == null) return Result.error("身份缺失");
        return Result.success(robotService.listRobots(ownerId));
    }

    @PutMapping("/{robotId}")
    public Result<Void> updateRobot(@PathVariable Long robotId, @RequestBody Map<String, Object> params, jakarta.servlet.http.HttpServletRequest request) {
        robotService.requireOwnerOrAdmin(currentUserId(request), robotId);
        robotService.updateRobot(robotId, params);
        return Result.success();
    }

    @DeleteMapping("/{robotId}")
    public Result<Void> deleteRobot(@PathVariable Long robotId, jakarta.servlet.http.HttpServletRequest request) {
        robotService.requireOwnerOrAdmin(currentUserId(request), robotId);
        robotService.deleteRobot(robotId);
        return Result.success();
    }

    @GetMapping("/{robotId}/ai-config")
    public Result<AiConfig> getAiConfig(@PathVariable Long robotId, jakarta.servlet.http.HttpServletRequest request) {
        robotService.requireOwnerOrAdmin(currentUserId(request), robotId);
        AiConfig config = robotService.getAiConfig(robotId);
        if (config != null) config.setApiKey(null);
        return Result.success(config);
    }

    @PostMapping("/{robotId}/ai-config")
    public Result<Void> saveAiConfig(@PathVariable Long robotId, @RequestBody Map<String, Object> params, jakarta.servlet.http.HttpServletRequest request) {
        robotService.requireOwnerOrAdmin(currentUserId(request), robotId);
        Long aiConfigId = params.get("aiConfigId") != null ? Long.valueOf(params.get("aiConfigId").toString()) : null;
        Map<String, Object> updateParams = new HashMap<>();
        updateParams.put("aiConfigId", aiConfigId);
        robotService.updateRobot(robotId, updateParams);
        return Result.success();
    }

    @GetMapping("/rules/{robotId}")
    public Result<List<RobotRule>> getRules(@PathVariable Long robotId, jakarta.servlet.http.HttpServletRequest request) {
        robotService.requireOwnerOrAdmin(currentUserId(request), robotId);
        return Result.success(robotService.getRules(robotId));
    }

    @PostMapping("/rules/{robotId}")
    public Result<RobotRule> addRule(@PathVariable Long robotId, @RequestBody RobotRule rule, jakarta.servlet.http.HttpServletRequest request) {
        robotService.requireOwnerOrAdmin(currentUserId(request), robotId);
        return Result.success(robotService.addRule(robotId, rule));
    }

    @PutMapping("/rules/{ruleId}")
    public Result<Void> updateRule(@PathVariable Long ruleId, @RequestBody RobotRule rule, jakarta.servlet.http.HttpServletRequest request) {
        RobotRule existing = robotService.requireRuleAccess(currentUserId(request), ruleId);
        rule.setRobotId(existing.getRobotId());
        robotService.updateRule(ruleId, rule);
        return Result.success();
    }

    @DeleteMapping("/rules/{ruleId}")
    public Result<Void> deleteRule(@PathVariable Long ruleId, jakarta.servlet.http.HttpServletRequest request) {
        RobotRule existing = robotService.requireRuleAccess(currentUserId(request), ruleId);
        robotService.deleteRule(ruleId);
        return Result.success();
    }

    @PostMapping("/chat/{robotId}")
    public Result<Map<String, String>> chat(@PathVariable Long robotId, @RequestBody Map<String, Object> params, jakarta.servlet.http.HttpServletRequest request) {
        String content = (String) params.get("content");

        // 先匹配自定义规则（关键字/正则/Webhook）
        String matched = robotService.matchRule(robotId, content);
        String reply;
        if (matched != null) {
            reply = matched;
        } else {
            // 再尝试 AI 对话
            AiConfig config = robotService.getAiConfig(robotId);
            if (config == null) return Result.error("机器人未配置AI");
            @SuppressWarnings("unchecked")
            List<String> history = (List<String>) params.getOrDefault("history", new ArrayList<>());
            reply = aiService.chatForUser(currentUserId(request), config, history, content,
                    com.wujie.im.service.ai.AiCallBilling.Context.forClient(com.wujie.im.service.growth.AiCreditRequests.Kind.CONFIG_TEST,
                            request.getHeader("Idempotency-Key"), null, "robot:" + robotId)).text();
        }

        Map<String, String> result = new HashMap<>();
        result.put("reply", reply);
        return Result.success(result);
    }
    private Long currentUserId(jakarta.servlet.http.HttpServletRequest request) {
        return (Long) request.getAttribute(com.wujie.im.common.JwtAuthInterceptor.ATTR_USER_ID);
    }
}
