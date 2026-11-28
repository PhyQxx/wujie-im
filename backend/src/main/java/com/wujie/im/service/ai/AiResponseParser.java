package com.wujie.im.service.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wujie.im.exception.BusinessException;

final class AiResponseParser {
    private static final ObjectMapper JSON = new ObjectMapper();
    static String content(String response) {
        return content(response, tokens -> {});
    }
    static String content(String response, java.util.function.LongConsumer tokens) {
        try {
            var node = JSON.readTree(response);
            String content = node.path("choices").path(0).path("message").path("content").asText("");
            if (node.has("error") || content.isBlank()) throw new IllegalArgumentException();
            tokens.accept(Math.max(0, node.path("usage").path("total_tokens").asLong(0)));
            return content;
        } catch (Exception ignored) {
            throw new BusinessException(502, "模型响应格式异常或内容为空");
        }
    }
}
