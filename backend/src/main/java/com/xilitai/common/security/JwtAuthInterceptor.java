package com.xilitai.common.security;

import com.xilitai.common.web.AuthContext;
import com.xilitai.common.web.BusinessException;
import com.xilitai.common.web.ErrorCode;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.List;

/**
 * JWT 认证拦截器：解析 Authorization: Bearer 令牌，把 {@link AuthUserContext} 放入请求属性，
 * 并同步写入 A 域 {@link AuthContext} 供任务/用户/班级控制器读取。
 *
 * <p>白名单路径（如登录、健康检查）不在此拦截器校验；由 {@link SecurityWebConfig} 配置排除。
 * 令牌缺失或非法时抛 {@link BusinessException}（1001/1003）。
 * mock 令牌在 {@code xilitai.auth.mock-token-enabled=true} 时放行，由 {@code MockTokenAuthFilter}
 * 预先绑定 {@link AuthContext}，本拦截器据此补齐 {@link AuthUserContext}。</p>
 */
@Component
public class JwtAuthInterceptor implements HandlerInterceptor {

    private static final String MOCK_PREFIX = "Bearer mock.";

    private final JwtTokenProvider tokenProvider;
    private final boolean mockTokenEnabled;

    public JwtAuthInterceptor(JwtTokenProvider tokenProvider,
                              @Value("${xilitai.auth.mock-token-enabled:true}") boolean mockTokenEnabled) {
        this.tokenProvider = tokenProvider;
        this.mockTokenEnabled = mockTokenEnabled;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header == null || !header.startsWith("Bearer ")) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
        if (header.startsWith(MOCK_PREFIX)) {
            if (!mockTokenEnabled) {
                throw new BusinessException(ErrorCode.TOKEN_EXPIRED);
            }
            Long userId = AuthContext.userId(request);
            if (userId == null) {
                throw new BusinessException(ErrorCode.UNAUTHORIZED);
            }
            List<String> roles = AuthContext.roles(request);
            String activeRole = roles.isEmpty() ? null : roles.get(0);
            bindUserContext(request, new AuthUserContext(userId, roles, activeRole));
            return true;
        }
        String token = header.substring("Bearer ".length()).trim();
        try {
            Claims claims = tokenProvider.parseToken(token);
            long userId = Long.parseLong(claims.getSubject());
            @SuppressWarnings("unchecked")
            List<String> roles = claims.get("roles", List.class);
            String activeRole = claims.get("activeRole", String.class);
            List<String> safeRoles = roles == null ? List.of() : roles;
            AuthUserContext context = new AuthUserContext(userId, safeRoles, activeRole);
            bindUserContext(request, context);
            AuthContext.bind(request, userId, null,
                    activeRole == null ? safeRoles : List.of(activeRole));
            return true;
        } catch (JwtException | NumberFormatException ex) {
            throw new BusinessException(ErrorCode.TOKEN_EXPIRED);
        }
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response,
                                Object handler, Exception ex) {
        request.removeAttribute(AuthUserArgumentResolver.REQUEST_ATTR);
        request.removeAttribute(AuthContext.USER_ID);
        request.removeAttribute(AuthContext.LOGIN_NAME);
        request.removeAttribute(AuthContext.ROLES);
    }

    private void bindUserContext(HttpServletRequest request, AuthUserContext context) {
        request.setAttribute(AuthUserArgumentResolver.REQUEST_ATTR, context);
    }
}
