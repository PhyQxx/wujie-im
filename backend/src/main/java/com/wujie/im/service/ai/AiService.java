package com.wujie.im.service.ai;

import com.wujie.im.entity.AiConfig;
import com.wujie.im.exception.BusinessException;
import com.wujie.im.service.growth.AiCreditRequests.Kind;
import com.wujie.im.service.growth.AiCreditRequests.State;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.function.LongConsumer;

@Service
public class AiService {
    @Autowired private MiniMaxService miniMaxService;
    @Autowired private GlmService glmService;
    @Autowired private DeepSeekService deepSeekService;
    @Autowired private CustomAiService customAiService;
    @Autowired private AiCallBilling billing;

    public String chatForUser(Long userId, AiConfig config, List<String> history, String input) {
        return chatForUser(userId, config, history, input, AiCallBilling.Context.forClient(Kind.CONFIG_TEST, null, null, "config")).text();
    }

    public AiCallBilling.Response chatForUser(long userId, AiConfig config, List<String> history, String input,
                                              AiCallBilling.Context context) {
        var call = billing.start(userId, context, input, AiCallBilling.RequestSpec.of(config, history));
        var replay = call.replay();
        if (replay != null) return replay;
        long[] tokens = {0};
        State state = State.FAILED;
        String reply = null;
        String error = null;
        try {
            reply = chat(config, history, input, value -> tokens[0] = value, call::dispatch);
            if (reply == null || reply.isBlank()) throw new BusinessException(502, "模型未返回内容");
            state = State.COMPLETED;
            return call.response(reply, true);
        } catch (RuntimeException e) {
            if (e instanceof BusinessException business && "AI_PROVIDER_TIMEOUT".equals(business.getReason())) {
                state = State.TIMED_OUT;
            }
            error = AiRequestLogService.summarize(e);
            throw e;
        } finally {
            call.finish(state, reply, tokens[0], error);
        }
    }

    private String chat(AiConfig config, List<String> history, String input, LongConsumer tokens, Runnable beforeSend) {
        return switch (config.getProvider()) {
            case "MINIMAX" -> miniMaxService.chat(config, history, input, tokens, beforeSend);
            case "GLM" -> glmService.chat(config, history, input, tokens, beforeSend);
            case "DEEPSEEK" -> deepSeekService.chat(config, history, input, tokens, beforeSend);
            case "CUSTOM" -> customAiService.chat(config, history, input, tokens, beforeSend);
            default -> throw BusinessException.badRequest("不支持的 AI 提供商");
        };
    }
}
