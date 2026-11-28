package com.wujie.im.config;

import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.wujie.im.util.AesUtil;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

@Slf4j
@Component
@Order(Ordered.LOWEST_PRECEDENCE - 10)
public class CryptoResponseFilter extends OncePerRequestFilter {

    @Autowired
    private AesUtil aesUtil;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String uri = request.getRequestURI();


        if (!uri.startsWith("/api/message") && !uri.startsWith("/api/conversation")
                && !uri.startsWith("/api/friend") && !uri.startsWith("/api/robot")
                && !uri.startsWith("/api/group")) {
            filterChain.doFilter(request, response);
            return;
        }

        String method = request.getMethod();
        String contentType = request.getContentType();
        // POST/PUT 必须有 application/json content-type，GET 请求跳过此检查
        if (!"GET".equalsIgnoreCase(method) && (contentType == null || !contentType.contains("application/json"))) {
            filterChain.doFilter(request, response);
            return;
        }

        CachedBodyHttpServletResponse responseWrapper = new CachedBodyHttpServletResponse(response);

        try {
            filterChain.doFilter(request, responseWrapper);
        } catch (Exception e) {
            log.error("[CryptoResponse] 处理请求异常", e);
            throw e;
        }


        if (responseWrapper.isCommitted()) {
            return;
        }

        try {
            String raw = responseWrapper.getCaptureString();

            if (raw == null || raw.isEmpty()) {
                return;
            }

            JSONObject json = JSONUtil.parseObj(raw);
            if (json.containsKey("data") && json.get("data") != null) {
                String dataStr = JSONUtil.toJsonStr(json.get("data"));
                String encrypted = aesUtil.encrypt(dataStr);
                json.set("data", encrypted);
            }

            String encryptedJson = json.toString();
            byte[] encryptedBytes = encryptedJson.getBytes(StandardCharsets.UTF_8);

            response.setContentLength(encryptedBytes.length);
            response.setContentType("application/json");
            response.getOutputStream().write(encryptedBytes);
            response.getOutputStream().flush();

        } catch (Exception e) {
            log.error("[CryptoResponse] 加密响应失败: {}", e.getMessage(), e);
            responseWrapper.writeToClient();
        }
    }
}
