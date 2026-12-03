package com.wujie.im.service.ai;

import com.wujie.im.entity.AiConfig;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
public class GlmService {
    @Value("${wujie.im.ai.glm.api-url}")
    private String apiUrl;

    public String chat(AiConfig config, List<String> history, String userMessage) {
        return chat(config, history, userMessage, tokens -> {});
    }

    public String chat(AiConfig config, List<String> history, String userMessage, java.util.function.LongConsumer tokens) {
        return chat(config, history, userMessage, tokens, () -> {});
    }

    public String chat(AiConfig config, List<String> history, String userMessage, java.util.function.LongConsumer tokens,
                       Runnable beforeSend) {
        String targetUrl = (config.getApiUrl() != null && !config.getApiUrl().isBlank()) ? config.getApiUrl() : apiUrl;
        targetUrl = chatCompletionUrl(targetUrl);
        log.info("[GLM Request] targetUrl: {}, model: {}", targetUrl, config.getModel());
        try {
            URL url = new URL(targetUrl);
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(60000);
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Authorization", "Bearer " + config.getApiKey());
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setDoOutput(true);

            Map<String, Object> body = new HashMap<>();
            body.put("model", config.getModel());
            body.put("temperature", config.getTemperature());
            body.put("max_tokens", config.getMaxTokens());

            List<Map<String, String>> messages = new ArrayList<>();
            if (config.getSystemPrompt() != null && !config.getSystemPrompt().isBlank()) {
                Map<String, String> sysMsg = new HashMap<>();
                sysMsg.put("role", "system");
                sysMsg.put("content", config.getSystemPrompt());
                messages.add(sysMsg);
            }
            for (String h : history) {
                Map<String, String> m = new HashMap<>();
                if (h.startsWith("assistant:")) {
                    m.put("role", "assistant");
                    m.put("content", h.substring(10));
                } else if (h.startsWith("user:")) {
                    m.put("role", "user");
                    m.put("content", h.substring(5));
                } else {
                    m.put("role", "user");
                    m.put("content", h);
                }
                messages.add(m);
            }
            Map<String, String> msg = new HashMap<>();
            msg.put("role", "user");
            msg.put("content", userMessage);
            messages.add(msg);
            body.put("messages", messages);

            String json = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(body);
            conn.setInstanceFollowRedirects(false);
            beforeSend.run();
            try (OutputStream os = conn.getOutputStream()) {
                os.write(json.getBytes(StandardCharsets.UTF_8));
            }

            int code = conn.getResponseCode();
            if (code == 200) {
                try (java.util.Scanner s = new java.util.Scanner(conn.getInputStream())) {
                    String resp = s.useDelimiter("\\A").next();
                    return parseGlmResponse(resp, tokens);
                }
            } else {
                try (java.util.Scanner s = new java.util.Scanner(conn.getErrorStream())) {
                    String err = s.hasNext() ? s.useDelimiter("\\A").next() : "无错误详情";
                    log.error("Model request failed: HTTP {}", code);
                    throw new com.wujie.im.exception.BusinessException(502, "模型服务请求失败，HTTP " + code);
                }
            }
        } catch (Exception e) {
            log.error("GLM API error", e);
            if (e instanceof com.wujie.im.exception.BusinessException business) throw business;
            if (e instanceof java.net.SocketTimeoutException) {
                throw new com.wujie.im.exception.BusinessException(502, "模型服务连接超时", "AI_PROVIDER_TIMEOUT");
            }
            throw new com.wujie.im.exception.BusinessException(502, "模型服务连接异常或超时，请检查配置后重试");
        }
    }

    static String chatCompletionUrl(String url) {
        if (url == null) return null;
        if (url.endsWith("/v4")) return url + "/chat/completions";
        if (url.endsWith("/v4/")) return url + "chat/completions";
        return url;
    }

    private String parseGlmResponse(String resp, java.util.function.LongConsumer tokens) {
        return AiResponseParser.content(resp, tokens);
    }
}
