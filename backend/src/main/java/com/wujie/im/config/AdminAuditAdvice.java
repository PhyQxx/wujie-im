package com.wujie.im.config;
import com.wujie.im.common.Result;
import com.wujie.im.service.AdminAuditService;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;
import org.springframework.core.MethodParameter;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.*;
import org.springframework.beans.factory.annotation.Autowired;
import lombok.extern.slf4j.Slf4j;
@Slf4j
@ControllerAdvice
public class AdminAuditAdvice implements ResponseBodyAdvice<Object> {
 @Autowired private AdminAuditService audit;
 public boolean supports(MethodParameter p, Class<? extends HttpMessageConverter<?>> c) { return true; }
 public Object beforeBodyWrite(Object body, MethodParameter p, MediaType type, Class<? extends HttpMessageConverter<?>> c, ServerHttpRequest request, ServerHttpResponse response) {
  if (request instanceof ServletServerHttpRequest servlet && body instanceof Result<?> result) {
   var raw = servlet.getServletRequest();
   Long actor = (Long)raw.getAttribute("userId");
   if (actor != null && raw.getRequestURI().startsWith("/api/admin/") && !java.util.Set.of("GET","HEAD","OPTIONS").contains(raw.getMethod())) {
    try { audit.record(actor,raw.getMethod(),raw.getRequestURI(),result.getCode()); }
    catch (Exception e) { log.error("Unable to record administrator operation",e); }
   }
  }
  return body;
 }
}
