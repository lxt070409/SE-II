package com.xilitai.common.web;

import jakarta.servlet.http.HttpServletRequest;

import java.util.List;

/** 当前请求用户上下文。D 的真实 JWT 拦截器接入后，只需写入同名请求属性。 */
public final class AuthContext {

    public static final String USER_ID = "xilitai.userId";
    public static final String LOGIN_NAME = "xilitai.loginName";
    public static final String ROLES = "xilitai.roles";

    private AuthContext() {
    }

    public static Long userId(HttpServletRequest request) {
        Object value = request.getAttribute(USER_ID);
        return value instanceof Long id ? id : null;
    }

    public static Long requireUserId(HttpServletRequest request) {
        Long userId = userId(request);
        if (userId == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
        return userId;
    }

    @SuppressWarnings("unchecked")
    public static List<String> roles(HttpServletRequest request) {
        Object value = request.getAttribute(ROLES);
        return value instanceof List<?> list ? (List<String>) list : List.of();
    }

    public static void bind(HttpServletRequest request, Long userId, String loginName, List<String> roles) {
        request.setAttribute(USER_ID, userId);
        request.setAttribute(LOGIN_NAME, loginName);
        request.setAttribute(ROLES, List.copyOf(roles));
    }
}