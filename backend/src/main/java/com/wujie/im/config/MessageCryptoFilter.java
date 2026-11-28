package com.wujie.im.config;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.wujie.im.common.Result;
import com.wujie.im.util.AesUtil;
import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Set;

@Component
@RequiredArgsConstructor
public class MessageCryptoFilter implements Filter {
    private static final Set<String> CRYPTO_PATHS = Set.of(
            "/api/message", "/api/conversation", "/api/friend", "/api/robot", "/api/group");
    private static final MediaType JSON_SUFFIX = new MediaType("application", "*+json");

    private final AesUtil aesUtil;
    private final ObjectMapper objectMapper;

    @Bean
    public FilterRegistrationBean<MessageCryptoFilter> registration() {
        FilterRegistrationBean<MessageCryptoFilter> registration = new FilterRegistrationBean<>();
        registration.setFilter(this);
        registration.setOrder(1);
        return registration;
    }

    @Override
    public void doFilter(ServletRequest servletRequest, ServletResponse servletResponse, FilterChain chain)
            throws IOException, ServletException {
        HttpServletRequest request = (HttpServletRequest) servletRequest;
        HttpServletResponse response = (HttpServletResponse) servletResponse;
        if (!canHaveEncryptedBody(request)) {
            chain.doFilter(request, response);
            return;
        }

        CachedBodyHttpServletRequest wrapped = new CachedBodyHttpServletRequest(request);
        ObjectNode body = readObject(wrapped.getBody());
        if (body != null && body.path("data").isTextual()) {
            ObjectNode decrypted = readObject(aesUtil.decrypt(body.path("data").textValue()));
            if (decrypted == null) {
                response.setStatus(HttpServletResponse.SC_BAD_REQUEST);
                response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                response.setCharacterEncoding(StandardCharsets.UTF_8.name());
                response.getWriter().write(objectMapper.writeValueAsString(Result.error(400, "加密请求数据无效")));
                return;
            }
            body.setAll(decrypted);
            body.remove("data");
            wrapped.setBody(objectMapper.writeValueAsString(body));
        }
        chain.doFilter(wrapped, response);
    }

    private boolean canHaveEncryptedBody(HttpServletRequest request) {
        if (!"POST".equals(request.getMethod()) && !"PUT".equals(request.getMethod())) return false;
        if (request.getContentLengthLong() == 0 || request.getContentType() == null) return false;
        String path = request.getRequestURI().substring(request.getContextPath().length());
        if (CRYPTO_PATHS.stream().noneMatch(prefix -> path.equals(prefix) || path.startsWith(prefix + "/"))) return false;
        try {
            MediaType type = MediaType.parseMediaType(request.getContentType());
            return MediaType.APPLICATION_JSON.includes(type) || JSON_SUFFIX.includes(type);
        } catch (InvalidMediaTypeException ignored) {
            return false;
        }
    }

    private ObjectNode readObject(String body) {
        if (body == null || body.isBlank()) return null;
        try {
            return objectMapper.readTree(body) instanceof ObjectNode node ? node : null;
        } catch (JsonProcessingException ignored) {
            // Let MVC handle JSON validation when the original body is not an encryption envelope.
            return null;
        }
    }
}
