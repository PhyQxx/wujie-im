package com.wujie.im.service.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wujie.im.entity.AiConfig;
import com.wujie.im.exception.BusinessException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import java.net.HttpURLConnection;
import java.net.URI;
import java.io.*;
import java.nio.charset.StandardCharsets;
import com.wujie.im.service.growth.AiCreditRequests.Kind;
import com.wujie.im.service.growth.AiCreditRequests.State;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

@Service
@Slf4j
public class StreamingAiService {
    @org.springframework.beans.factory.annotation.Autowired
    private AiUsageService usage;
    @org.springframework.beans.factory.annotation.Autowired private AiCallBilling billing;
    @org.springframework.beans.factory.annotation.Value("${wujie.im.ai.glm.api-url}")
    private String glmUrl;
    @org.springframework.beans.factory.annotation.Value("${wujie.im.ai.deepseek.api-url}")
    private String deepSeekUrl;
    @org.springframework.beans.factory.annotation.Value("${wujie.im.ai.minimax.api-url}")
    private String miniMaxUrl;
    private record Active(Long userId, HttpURLConnection connection) {}
    private final Map<String, Active> active = new ConcurrentHashMap<>();
    private final Set<String> stopped = ConcurrentHashMap.newKeySet();
    private final ObjectMapper json = new ObjectMapper();

    public void stop(Long userId, String id) {
        Active request = active.get(id);
        if (request == null) return;
        if (!userId.equals(request.userId())) throw BusinessException.forbidden("无权停止该回复");
        stopped.add(id);
        request.connection().disconnect();
    }

    public String chat(Long userId, String id, AiConfig config, List<String> history, String input, Consumer<String> delta) {
        return chat(userId, id, config, history, input, delta, AiCallBilling.Context.forClient(Kind.PRIVATE_CHAT, id, null, "private")).text();
    }

    public AiCallBilling.Response chat(Long userId, String id, AiConfig config, List<String> history, String input,
                                      Consumer<String> delta, AiCallBilling.Context context) {
        String url = config.getApiUrl();
        if (url == null || url.isBlank()) url = switch (config.getProvider()) {
            case "GLM" -> glmUrl;
            case "DEEPSEEK" -> deepSeekUrl;
            case "MINIMAX" -> miniMaxUrl;
            default -> throw BusinessException.badRequest("请配置模型地址");
        };
        if ("GLM".equals(config.getProvider())) {
            url = GlmService.chatCompletionUrl(url);
        } else if ("CUSTOM".equals(config.getProvider()) && !url.contains("/chat/completions")) {
            url += (url.endsWith("/") ? "" : "/") + "chat/completions";
        }
        var call = (billing == null ? new AiCallBilling(null, usage, null) : billing)
                .start(userId, context, input, AiCallBilling.RequestSpec.of(config, history));
        var replay = call.replay();
        if (replay != null) return replay;
        long tokens = 0;
        State state = State.FAILED;
        String reply = null;
        String error = null;
        boolean finished = false;
        boolean interrupted = false;
        StringBuilder answer = new StringBuilder();
        HttpURLConnection connection = null;
        try {
            URI uri = URI.create(url);
            if (!Set.of("http", "https").contains(uri.getScheme())) throw BusinessException.badRequest("模型地址仅支持 HTTP/HTTPS");
            connection = (HttpURLConnection) uri.toURL().openConnection();
            connection.setConnectTimeout(10000); connection.setReadTimeout(60000);
            connection.setRequestMethod("POST"); connection.setDoOutput(true);
            connection.setRequestProperty("Authorization", "Bearer " + config.getApiKey());
            connection.setRequestProperty("Content-Type", "application/json");
            active.put(id, new Active(userId, connection));
            List<Map<String, String>> messages = new ArrayList<>();
            if (config.getSystemPrompt() != null && !config.getSystemPrompt().isBlank()) messages.add(Map.of("role", "system", "content", config.getSystemPrompt()));
            for (String item : history) {
                boolean assistant = item.startsWith("assistant:");
                messages.add(Map.of("role", assistant ? "assistant" : "user", "content", item.replaceFirst("^(assistant|user):", "")));
            }
            messages.add(Map.of("role", "user", "content", input));
            Map<String, Object> body = new HashMap<>();
            body.put("model", config.getModel()); body.put("messages", messages); body.put("stream", true);
            if (config.getTemperature() != null) body.put("temperature", config.getTemperature());
            if (config.getMaxTokens() != null) body.put("max_tokens", config.getMaxTokens());
            byte[] payload = json.writeValueAsBytes(body);
            connection.setInstanceFollowRedirects(false);
            if (!stopped.contains(id)) {
                call.dispatch();
                try (OutputStream output = connection.getOutputStream()) { output.write(payload); }
            }
            if (stopped.contains(id)) {
                state = State.STOPPED;
                reply = "（已停止生成）";
                return call.response(reply, false);
            }
            int status = connection.getResponseCode();
            if (status != HttpURLConnection.HTTP_OK) {
                log.warn("模型流式请求失败: status={}, configId={}, provider={}, model={}, host={}, path={}",
                        status, config.getId(), config.getProvider(), config.getModel(), uri.getHost(), uri.getRawPath());
                throw new BusinessException(502, "模型流式请求失败，HTTP " + status);
            }
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while (!stopped.contains(id) && (line = reader.readLine()) != null) {
                    if (!line.startsWith("data:")) continue;
                    String value = line.substring(5).trim();
                    if (value.equals("[DONE]")) { finished = true; break; }
                    if (value.isBlank()) continue;
                    var node = json.readTree(value);
                    if (node.has("usage")) tokens = node.path("usage").path("total_tokens").asLong(tokens);
                    if (node.has("error")) throw new BusinessException(502, "模型流式响应失败");
                    var choice = node.path("choices").path(0);
                    String finishReason = choice.path("finish_reason").asText("");
                    if ("stop".equals(finishReason)) finished = true;
                    else if (!finishReason.isEmpty()) interrupted = true;
                    String chunk = choice.path("delta").path("content").asText("");
                    if (!chunk.isEmpty()) { answer.append(chunk); delta.accept(chunk); }
                }
            }
            if (stopped.contains(id)) {
                state = State.STOPPED;
                reply = answer + "\n（已停止生成）";
            } else {
                if ((!finished && !interrupted) || answer.toString().isBlank()) {
                    throw new BusinessException(502, "模型未返回完整内容");
                }
                state = interrupted ? State.FAILED : State.COMPLETED;
                if (interrupted) error = "模型提前结束";
                reply = answer + (interrupted ? "\n（模型提前结束）" : "");
            }
            return call.response(reply, state == State.COMPLETED);
        } catch (Exception e) {
            if (stopped.contains(id)) {
                state = State.STOPPED;
                reply = answer + "\n（已停止生成）";
                return call.response(reply, false);
            }
            error = AiRequestLogService.summarize(e);
            if (e instanceof BusinessException business) throw business;
            if (e instanceof java.net.SocketTimeoutException) state = State.TIMED_OUT;
            throw new BusinessException(502, "模型连接失败或超时");
        } finally {
            active.remove(id);
            stopped.remove(id);
            if (connection != null) connection.disconnect();
            call.finish(state, reply, tokens, error);
        }
    }
}
