package com.xilitai.common.web;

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
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * mock 令牌通道的激活角色解析（M2 双通道收口）。
 *
 * <p>断言的口径：{@link AuthContext#ROLES} 首位即本次进入角色，其余为本人其余授权角色；
 * 这样 {@code JwtAuthInterceptor} 的 mock 分支取 {@code roles.get(0)} 得到的 activeRole
 * 与真实 JWT 的 activeRole claim 语义一致，MSW 登录页选定的角色不会在服务端被丢掉。</p>
 */
@DisplayName("mock 令牌通道的激活角色绑定")
class MockTokenAuthFilterTest {

    private final UserMapper userMapper = mock(UserMapper.class);

    private MockHttpServletRequest requestWith(String authorization) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", authorization);
        return request;
    }

    /** {@code userType} 用 schema {@code ck_sys_user_type} 的合法单字母码（A/N/J/T/S），不用角色码。 */
    private void givenUser(String loginName, String userType, String status, String... roles) {
        User user = new User();
        user.setUserId(1L);
        user.setLoginName(loginName);
        user.setUserType(userType);
        user.setStatus(status);
        when(userMapper.findByLoginName(loginName)).thenReturn(user);
        when(userMapper.listRolesByUserId(1L)).thenReturn(List.of(roles).stream().map(code -> {
            UserRoleRow row = new UserRoleRow();
            row.setUserId(1L);
            row.setRoleCode(code);
            return row;
        }).toList());
    }

    private void run(MockTokenAuthFilter filter, MockHttpServletRequest request) throws Exception {
        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());
    }

    @Test
    @DisplayName("四段式令牌把登录页选定的角色作为激活角色置首，并保留其余授权角色")
    void bindsSelectedActiveRoleFirst() throws Exception {
        givenUser("admin", "A", "ACTIVE", "ADMIN", "ANNOTATOR");
        MockHttpServletRequest request = requestWith("Bearer mock.admin.ANNOTATOR.1700000000000");

        run(new MockTokenAuthFilter(userMapper, true), request);

        assertThat(AuthContext.requireUserId(request)).isEqualTo(1L);
        assertThat(AuthContext.roles(request)).containsExactly("ANNOTATOR", "ADMIN");
    }

    @Test
    @DisplayName("两段式旧令牌按 user_type 主角色解析激活角色，不依赖角色查询顺序")
    void legacyTokenResolvesPrimaryRoleByUserType() throws Exception {
        givenUser("admin", "A", "ACTIVE", "ANNOTATOR", "ADMIN");
        MockHttpServletRequest request = requestWith("Bearer mock.admin.1700000000000");

        run(new MockTokenAuthFilter(userMapper, true), request);

        assertThat(AuthContext.roles(request)).containsExactly("ADMIN", "ANNOTATOR");
    }

    @Test
    @DisplayName("指定的角色不在本人授权范围内时不绑定身份，交由拦截器返回 1001")
    void rejectsRoleOutsideGrant() throws Exception {
        givenUser("admin", "A", "ACTIVE", "ADMIN", "ANNOTATOR");
        MockHttpServletRequest request = requestWith("Bearer mock.admin.TEACHER.1700000000000");

        run(new MockTokenAuthFilter(userMapper, true), request);

        assertThat(AuthContext.userId(request)).isNull();
        assertThat(AuthContext.roles(request)).isEmpty();
    }

    @Test
    @DisplayName("无授权角色的账号不绑定身份")
    void rejectsUserWithoutRoles() throws Exception {
        givenUser("norole", "A", "ACTIVE");
        MockHttpServletRequest request = requestWith("Bearer mock.norole.ADMIN.1700000000000");

        run(new MockTokenAuthFilter(userMapper, true), request);

        assertThat(AuthContext.userId(request)).isNull();
    }

    @Test
    @DisplayName("停用账号不绑定身份")
    void rejectsDisabledUser() throws Exception {
        givenUser("admin", "A", "DISABLED", "ADMIN");
        MockHttpServletRequest request = requestWith("Bearer mock.admin.ADMIN.1700000000000");

        run(new MockTokenAuthFilter(userMapper, true), request);

        assertThat(AuthContext.userId(request)).isNull();
    }

    @Test
    @DisplayName("开关关闭（生产口径）时不解析 mock 令牌")
    void disabledBySwitch() throws Exception {
        givenUser("admin", "A", "ACTIVE", "ADMIN");
        MockHttpServletRequest request = requestWith("Bearer mock.admin.ADMIN.1700000000000");

        run(new MockTokenAuthFilter(userMapper, false), request);

        assertThat(AuthContext.userId(request)).isNull();
    }
}
