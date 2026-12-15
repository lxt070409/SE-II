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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * M0/M1 联调桥：解析前端 MSW 签发的 mock 令牌。
 *
 * <p>令牌形如 {@code mock.<loginName>.<activeRole>.<ts>}；M2 之前的两段式
 * {@code mock.<loginName>.<ts>} 仍兼容，此时激活角色按 {@code sys_user.user_type}
 * 的主角色解析，无主角色映射时取第一个授权角色（与 D 域 AuthService#resolveActiveRole 同口径）。</p>
 *
 * <p>绑定到 {@link AuthContext#ROLES} 的列表把激活角色放在首位、其余授权角色随后：
 * {@code JwtAuthInterceptor} 的 mock 分支取 {@code roles.get(0)} 作为 activeRole，
 * 因此 MSW 登录页选定的角色能在服务端生效，与真实 JWT 的 activeRole claim 一致；
 * 同时保留完整授权集合，供 {@code AuthUserContext#roles} 使用。</p>
 *
 * <p>正式 JWT 由 D 在 M1 的 security 过滤器处理；生产部署关闭本开关。</p>
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class MockTokenAuthFilter extends OncePerRequestFilter {

    private static final String MOCK_PREFIX = "Bearer mock.";

    /**
     * user_type -> 主角色，与 D 域 AuthService 的默认激活角色解析同口径。
     * 键是 {@code sys_user.user_type} 的合法取值（CHAR(1)，见 schema 的 {@code ck_sys_user_type}），
     * 不是角色码本身；写成角色码会让映射恒不命中、旧令牌一律退化为首个授权角色。
     */
    private static final Map<String, String> TYPE_TO_ROLE = Map.of(
            "A", "ADMIN",
            "N", "ANNOTATOR",
            "J", "ADJUDICATOR",
            "T", "TEACHER",
            "S", "STUDENT");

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
        if (parts.length < 3) {
            return;
        }
        User user = userMapper.findByLoginName(parts[1]);
        if (user == null || !"ACTIVE".equals(user.getStatus())) {
            return;
        }
        List<String> granted = userMapper.listRolesByUserId(user.getUserId()).stream()
                .map(row -> row.getRoleCode())
                .toList();
        if (granted.isEmpty()) {
            return;
        }
        // 四段式 mock.<loginName>.<activeRole>.<ts>：第三段是 MSW 登录页选定的本次进入角色
        String requested = parts.length >= 4 ? parts[2] : null;
        String activeRole = resolveActiveRole(requested, user.getUserType(), granted);
        if (activeRole == null) {
            // 指定角色不在本人授权范围内：不绑定身份，由 JwtAuthInterceptor 返回 1001
            return;
        }
        AuthContext.bind(request, user.getUserId(), user.getLoginName(), activeRoleFirst(activeRole, granted));
    }

    /** 与 D 域 AuthService#resolveActiveRole 同口径：指定角色须在授权内，否则取主角色，再否则取第一个。 */
    private static String resolveActiveRole(String requested, String userType, List<String> granted) {
        if (requested != null && !requested.isBlank()) {
            return granted.contains(requested) ? requested : null;
        }
        String primary = TYPE_TO_ROLE.get(userType);
        if (primary != null && granted.contains(primary)) {
            return primary;
        }
        return granted.get(0);
    }

    /** 激活角色置首、其余授权角色保留，使 mock 与真实 JWT 两条通道的 activeRole 语义一致。 */
    private static List<String> activeRoleFirst(String activeRole, List<String> granted) {
        List<String> ordered = new ArrayList<>(granted.size());
        ordered.add(activeRole);
        for (String role : granted) {
            if (!role.equals(activeRole)) {
                ordered.add(role);
            }
        }
        return List.copyOf(ordered);
    }
}