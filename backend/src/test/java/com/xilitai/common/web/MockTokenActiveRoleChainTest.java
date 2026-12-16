package com.xilitai.common.web;

import com.xilitai.common.security.AuthUserArgumentResolver;
import com.xilitai.common.security.AuthUserContext;
import com.xilitai.common.security.JwtAuthInterceptor;
import com.xilitai.common.security.JwtTokenProvider;
import com.xilitai.user.mapper.UserMapper;
import com.xilitai.user.model.User;
import com.xilitai.user.model.UserRoleRow;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * mock 令牌 → {@link MockTokenAuthFilter} → {@code JwtAuthInterceptor} → {@link AuthUserContext} 的链路断言
 * （M2 双通道收口）。
 *
 * <p>{@code MockTokenAuthFilterTest} 只证明过滤器把选定角色置首，D 域的 {@code JwtAuthInterceptorTest}
 * 只证明拦截器取 {@code roles.get(0)} 且用的是单角色绑定；「兼任账号在 mock 通道下也能按选定角色进入」
 * 这条端到端结论此前无人断言，本类补上，防止将来任一侧改动把收口退回并集语义。</p>
 *
 * <p>{@code AuthUserArgumentResolver.REQUEST_ATTR} 是包级私有，A 域测试不改 D 的可见性，
 * 按同一表达式取属性；D 若改属性名，本测试会失败并提示两侧对齐。</p>
 */
@DisplayName("mock 令牌通道的激活角色链路（过滤器 + 拦截器）")
class MockTokenActiveRoleChainTest {

    private static final String CONTEXT_ATTR = AuthUserArgumentResolver.class.getName() + ".AUTH";
    private static final String SECRET = "test-secret-0123456789abcdef0123456789abcdef";

    private final UserMapper userMapper = mock(UserMapper.class);
    private final JwtTokenProvider tokenProvider = new JwtTokenProvider(SECRET, 8);
    private final JwtAuthInterceptor interceptor = new JwtAuthInterceptor(tokenProvider, true);
    private final MockTokenAuthFilter filter = new MockTokenAuthFilter(userMapper, true);

    /** 兼任账号：与 seed 的 admin（user_type='A'，授权 ADMIN+ANNOTATOR）同形，角色查询顺序把 ANNOTATOR 放在前面。 */
    private void givenMultiRoleAdmin() {
        User user = new User();
        user.setUserId(1L);
        user.setLoginName("admin");
        user.setUserType("A");
        user.setStatus("ACTIVE");
        when(userMapper.findByLoginName("admin")).thenReturn(user);
        when(userMapper.listRolesByUserId(1L)).thenReturn(List.of(role("ANNOTATOR"), role("ADMIN")));
    }

    private static UserRoleRow role(String code) {
        UserRoleRow row = new UserRoleRow();
        row.setUserId(1L);
        row.setRoleCode(code);
        return row;
    }

    private MockHttpServletRequest passThroughFilter(String authorization) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", authorization);
        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());
        return request;
    }

    private AuthUserContext intercept(MockHttpServletRequest request) {
        assertThat(interceptor.preHandle(request, new MockHttpServletResponse(), new Object())).isTrue();
        return (AuthUserContext) request.getAttribute(CONTEXT_ATTR);
    }

    @Test
    @DisplayName("四段式令牌：链路末端的 activeRole 就是登录页选定的角色，授权集合完整保留")
    void selectedRoleSurvivesTheChain() throws Exception {
        givenMultiRoleAdmin();

        AuthUserContext context = intercept(passThroughFilter("Bearer mock.admin.ANNOTATOR.1700000000000"));

        assertThat(context.userId()).isEqualTo(1L);
        assertThat(context.activeRole()).isEqualTo("ANNOTATOR");
        assertThat(context.roles()).containsExactly("ANNOTATOR", "ADMIN");
        assertThat(context.hasRole("ADMIN")).isTrue();
    }

    @Test
    @DisplayName("同一账号改选 ADMIN：activeRole 随之切换，不再固定为角色查询顺序的首个")
    void selectedAdminRoleSurvivesTheChain() throws Exception {
        givenMultiRoleAdmin();

        AuthUserContext context = intercept(passThroughFilter("Bearer mock.admin.ADMIN.1700000000000"));

        assertThat(context.activeRole()).isEqualTo("ADMIN");
        assertThat(context.roles()).containsExactly("ADMIN", "ANNOTATOR");
    }

    @Test
    @DisplayName("两段式旧令牌：按 user_type 主角色解析，ANNOTATOR 在查询顺序里靠前也不影响")
    void legacyTokenUsesPrimaryRoleOfUserType() throws Exception {
        givenMultiRoleAdmin();

        AuthUserContext context = intercept(passThroughFilter("Bearer mock.admin.1700000000000"));

        assertThat(context.activeRole()).isEqualTo("ADMIN");
    }

    @Test
    @DisplayName("令牌里的角色不在授权范围内：过滤器不绑定身份，拦截器直接 1001，不静默降级")
    void roleOutsideGrantEndsUnauthorized() throws Exception {
        givenMultiRoleAdmin();
        MockHttpServletRequest request = passThroughFilter("Bearer mock.admin.TEACHER.1700000000000");

        assertThatThrownBy(() -> interceptor.preHandle(request, new MockHttpServletResponse(), new Object()))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo(1001));
    }
}
