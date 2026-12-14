package com.xilitai.common.web;

import com.xilitai.user.mapper.UserMapper;
import com.xilitai.user.model.User;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

/**
 * M0/M1 联调桥：解析前端 MSW 签发的 mock.<loginName>.<ts> 令牌。
 * 正式 JWT 由 D 在 M1 的 security 过滤器处理；生产部署关闭本开关。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class MockTokenAuthFilter extends OncePerRequestFilter {

    private static final String MOCK_PREFIX = "Bearer mock.";

    private final UserMapper userMapper;
    private final boolean enabled;

    public MockTokenAuthFilter(UserMapper userMapper,
                               @Value("${xilitai.auth.mock-token-enabled:true}") boolean enabled) {
        this.userMapper = userMapper;
        this.enabled = enabled;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        if (enabled && request.getHeader("Authorization") != null
                && request.getHeader("Authorization").startsWith(MOCK_PREFIX)) {
            bindMockUser(request);
        }
        filterChain.doFilter(request, response);
    }

    private void bindMockUser(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        String[] parts = header.substring("Bearer ".length()).split("\\.");
        if (parts.length < 2) {
            return;
        }
        User user = userMapper.findByLoginName(parts[1]);
        if (user == null || !"ACTIVE".equals(user.getStatus())) {
            return;
        }
        List<String> roles = userMapper.listRolesByUserId(user.getUserId()).stream()
                .map(row -> row.getRoleCode())
                .toList();
        AuthContext.bind(request, user.getUserId(), user.getLoginName(), roles);
    }
}