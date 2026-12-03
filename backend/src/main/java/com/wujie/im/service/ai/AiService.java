package com.wujie.im.service.ai;

import com.wujie.im.entity.AiConfig;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import java.time.LocalDate;
import java.util.List;

@Slf4j
@Service
public class AiService {
    @Autowired
    private MiniMaxService miniMaxService;
    @Autowired
    private GlmService glmService;
    @Autowired
    private DeepSeekService deepSeekService;
    @Autowired
    private CustomAiService customAiService;
    @Autowired private AiUsageService usage;
    public String chatForUser(Long userId, AiConfig config, List<String> history, String input) {
        LocalDate usageDate = usage.reserve(userId);
        long started=System.currentTimeMillis();boolean success=false;long[] tokens={0};
        try { String result=chat(config,history,input,value -> tokens[0]=value);success=result!=null&&!result.isBlank();return result; }
        finally { try { usage.finish(userId,usageDate,success,tokens[0],System.currentTimeMillis()-started); } catch(Exception ignored) {} }
    }

    public String chat(AiConfig config, List<String> history, String userMessage) {
        return chat(config, history, userMessage, tokens -> {});
    }

    private String chat(AiConfig config, List<String> history, String userMessage, java.util.function.LongConsumer tokens) {
        String provider = config.getProvider();
        switch (provider) {
            case "MINIMAX":
                return miniMaxService.chat(config, history, userMessage, tokens);
            case "GLM":
                return glmService.chat(config, history, userMessage, tokens);
            case "DEEPSEEK":
                return deepSeekService.chat(config, history, userMessage, tokens);
            case "CUSTOM":
                return customAiService.chat(config, history, userMessage, tokens);
            default:
                throw new RuntimeException("不支持的AI提供商: " + provider);
        }
    }
}
