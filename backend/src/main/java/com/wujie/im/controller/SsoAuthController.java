package com.wujie.im.controller;

import com.wujie.im.common.RateLimit;
import com.wujie.im.common.Result;
import com.wujie.im.exception.BusinessException;
import com.wujie.im.service.AuthService;
import org.springframework.http.ResponseCookie;
import com.wujie.im.service.SsoOidcService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.io.IOException;
import java.util.Map;

import static com.wujie.im.service.SsoOidcService.rolesClaim;
import static com.wujie.im.service.SsoOidcService.stringClaim;
import static com.wujie.im.service.SsoOidcService.urlEncode;

/**
 * pnkx 统一登录（SSO）入口：
 * /api/auth/sso/login → 302 pnkx 授权页；
 * /api/auth/sso/callback → 换用户信息、映射本地账号、签发本系统双 token，
 * 经 URL fragment 回跳前端。路径在 /api/auth/** 鉴权白名单内。
 */
@Slf4j
@RestController
@RequestMapping("/api/auth/sso")
public class SsoAuthController {

    private final AuthService authService;
    private final SsoOidcService ssoOidcService;

    @Value("${sso.frontend-uri:http://localhost:3000}")
    private String frontendUri;

    public SsoAuthController(AuthService authService, SsoOidcService ssoOidcService) {
        this.authService = authService;
        this.ssoOidcService = ssoOidcService;
    }

    @GetMapping("/available")
    public Result<Boolean> available() { return Result.success(ssoOidcService.enabled()); }

    @RateLimit(permits = 20)
    @GetMapping("/login")
    public void login(@RequestParam(required = false) String inviteCode,
                      HttpServletRequest request, HttpServletResponse response) throws IOException {
        if (!ssoOidcService.enabled()) {
            redirectFailure(response, "pnkx 账号登录尚未配置，请联系管理员配置 SSO_ISSUER、SSO_CLIENT_ID 和 SSO_CLIENT_SECRET");
            return;
        }
        try {
            if (inviteCode != null) authService.validateInvite(inviteCode);
            var authorization = ssoOidcService.begin(callbackUri(request), inviteCode);
            setStateCookie(request, response, authorization.state(), authorization.binding(), 300);
            response.sendRedirect(authorization.url());
        } catch (BusinessException e) {
            redirectFailure(response, e.getMessage());
        }
    }

    @GetMapping("/callback")
    public void callback(@RequestParam(value = "code", required = false) String code,
                         @RequestParam(value = "state", required = false) String state,
                         @RequestParam(value = "error", required = false) String error,
                         HttpServletRequest request, HttpServletResponse response) throws IOException {
        if (!ssoOidcService.enabled()) {
            redirectFailure(response, "pnkx 账号登录尚未配置，请联系管理员配置 SSO_ISSUER、SSO_CLIENT_ID 和 SSO_CLIENT_SECRET");
            return;
        }
        if (error != null) {
            redirectFailure(response, "pnkx 授权失败：" + error);
            return;
        }
        var context = code == null ? null : ssoOidcService.consumeState(state, stateCookie(request, state));
        if (context == null) {
            redirectFailure(response, "SSO 状态校验失败，请重新登录");
            return;
        }
        setStateCookie(request, response, state, "", 0);
        try {
            Map<String, Object> claims = ssoOidcService.exchangeCodeForUserInfo(code, callbackUri(request));
            Map<String, String> result = authService.loginWithSso(
                    stringClaim(claims, "sub"),
                    stringClaim(claims, "preferred_username"),
                    stringClaim(claims, "name"),
                    rolesClaim(claims).contains("admin"), context.inviteCode());
            String userJson = "{\"userId\":\"" + result.get("userId") + "\",\"username\":\""
                    + escape(result.get("username")) + "\",\"role\":\"" + result.get("role") + "\"}";
            response.sendRedirect(frontendUri + "/sso/callback#access_token=" + result.get("accessToken")
                    + "&refresh_token=" + result.get("refreshToken")
                    + "&user=" + urlEncode(userJson));
        } catch (BusinessException e) {
            redirectFailure(response, e.getMessage());
        } catch (Exception e) {
            log.error("SSO 登录失败", e);
            redirectFailure(response, "SSO 登录失败，请重试");
        }
    }

    private String stateCookie(HttpServletRequest request, String state) {
        if (!SsoOidcService.validNonce(state) || request.getCookies() == null) return null;
        for (var cookie : request.getCookies()) {
            if (cookie.getName().equals("wujie_sso_" + state)) return cookie.getValue();
        }
        return null;
    }

    private void setStateCookie(HttpServletRequest request, HttpServletResponse response, String state, String binding, int age) {
        var cookie = ResponseCookie.from("wujie_sso_" + state, binding).httpOnly(true).sameSite("Lax")
                .secure(request.isSecure()).path(request.getContextPath() + "/api/auth/sso/callback").maxAge(age).build();
        response.addHeader("Set-Cookie", cookie.toString());
    }

    private String callbackUri(HttpServletRequest request) {
        return ServletUriComponentsBuilder.fromCurrentContextPath()
                .path("/api/auth/sso/callback").build().toUriString();
    }

    private void redirectFailure(HttpServletResponse response, String message) throws IOException {
        response.sendRedirect(frontendUri + "/login?sso_error=" + urlEncode(message));
    }

    private static String escape(String value) {
        return value == null ? "" : value.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
