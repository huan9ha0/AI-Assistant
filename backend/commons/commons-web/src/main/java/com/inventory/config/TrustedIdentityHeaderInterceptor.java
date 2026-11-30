package com.inventory.config;

import com.inventory.common.RequireRole;
import com.inventory.common.TrustedIdentityHeaders;
import com.inventory.common.UserContext;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Objects;

/** 将网关签发的可信身份 Header 恢复为请求上下文。 */
public class TrustedIdentityHeaderInterceptor implements HandlerInterceptor {
    private final String internalToken;

    public TrustedIdentityHeaderInterceptor(String internalToken) {
        if (internalToken == null || internalToken.isBlank()) {
            throw new IllegalArgumentException("internal.auth.token 不能为空");
        }
        this.internalToken = internalToken;
    }

    /** 校验内部密钥并恢复可信用户上下文。 */
    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws Exception {
        UserContext.clear();
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())
                || isPublicPath(request.getRequestURI())) {
            return true;
        }
        if (!matchesInternalToken(request.getHeader(TrustedIdentityHeaders.INTERNAL_TOKEN))) {
            write(response, 401, "请求未经过可信网关");
            return false;
        }

        String userIdValue = request.getHeader(TrustedIdentityHeaders.USER_ID);
        String roleIdValue = request.getHeader(TrustedIdentityHeaders.ROLE_ID);
        if (request.getRequestURI().startsWith("/api/")
                && (userIdValue == null || roleIdValue == null)) {
            write(response, 401, "缺少可信用户身份");
            return false;
        }
        try {
            UserContext.setUserId(parseNullableLong(userIdValue));
            UserContext.setRoleId(parseNullableLong(roleIdValue));
            UserContext.setMerchantId(parseNullableLong(request.getHeader(TrustedIdentityHeaders.MERCHANT_ID)));
        } catch (NumberFormatException ex) {
            UserContext.clear();
            write(response, 401, "可信用户身份格式非法");
            return false;
        }

        RequireRole requireRole = findRequiredRole(handler);
        if (requireRole != null
                && Arrays.stream(requireRole.value())
                .noneMatch(role -> Objects.equals(role, UserContext.getRoleId()))) {
            UserContext.clear();
            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
            writeBody(response, 403, "无权限访问");
            return false;
        }
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response,
                                Object handler, Exception ex) {
        UserContext.clear();
    }

    private boolean isPublicPath(String uri) {
        return "/api/auth/login".equals(uri)
                || "/api/auth/register".equals(uri)
                || "/api/merchants/search".equals(uri);
    }

    private boolean matchesInternalToken(String candidate) {
        if (candidate == null) {
            return false;
        }
        return MessageDigest.isEqual(internalToken.getBytes(StandardCharsets.UTF_8),
                candidate.getBytes(StandardCharsets.UTF_8));
    }

    private Long parseNullableLong(String value) {
        return value == null || value.isBlank() ? null : Long.valueOf(value);
    }

    private RequireRole findRequiredRole(Object handler) {
        return handler instanceof HandlerMethod handlerMethod
                ? handlerMethod.getMethodAnnotation(RequireRole.class)
                : null;
    }

    private void write(HttpServletResponse response, int status, String message)
            throws java.io.IOException {
        response.setStatus(status);
        writeBody(response, status, message);
    }

    private void writeBody(HttpServletResponse response, int code, String message)
            throws java.io.IOException {
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"code\":" + code + ",\"message\":\""
                + message + "\",\"data\":null}");
    }
}
