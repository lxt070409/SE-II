package com.xilitai.common.security;

import com.xilitai.common.web.BusinessException;
import com.xilitai.common.web.ErrorCode;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.List;

/**
 * JWT 认证拦截器：解析 Authorization: Bearer 令牌，把 {@link AuthUserContext} 放入请求属性。
 *
 * <p>白名单路径（如登录、健康检查）不在此拦截器校验；由 {@link SecurityWebConfig} 配置排除。
 * 令牌缺失或非法时抛 {@link BusinessException}（1001/1003），交由全局异常处理器统一返回。</p>
 */
@Component
public class JwtAuthInterceptor implements HandlerInterceptor {

    private final JwtTokenProvider tokenProvider;

    public JwtAuthInterceptor(JwtTokenProvider tokenProvider) {
        this.tokenProvider = tokenProvider;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header == null || !header.startsWith("Bearer ")) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
        String token = header.substring("Bearer ".length()).trim();
        try {
            Claims claims = tokenProvider.parseToken(token);
            long userId = Long.parseLong(claims.getSubject());
            @SuppressWarnings("unchecked")
            List<String> roles = claims.get("roles", List.class);
            String activeRole = claims.get("activeRole", String.class);
            AuthUserContext context = new AuthUserContext(userId, roles, activeRole);
            request.setAttribute(AuthUserArgumentResolver.REQUEST_ATTR, context);
            return true;
        } catch (JwtException | NumberFormatException ex) {
            throw new BusinessException(ErrorCode.TOKEN_EXPIRED);
        }
    }
}
