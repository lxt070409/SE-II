package com.xilitai.common.security;

import com.xilitai.common.web.AuthContext;
import com.xilitai.common.web.BusinessException;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtAuthInterceptorTest {

    private static final String SECRET = "test-secret-0123456789abcdef0123456789abcdef";
    private final JwtTokenProvider tokenProvider = new JwtTokenProvider(SECRET, 8);

    @Test
    void jwtParsesAndBindsAuthUserAndAuthContextThenCleansUp() {
        JwtAuthInterceptor interceptor = new JwtAuthInterceptor(tokenProvider, true);
        String token = tokenProvider.createToken(42L, List.of("ADMIN", "TEACHER"), "TEACHER");
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer " + token);

        assertThat(interceptor.preHandle(request, new MockHttpServletResponse(), new Object())).isTrue();

        AuthUserContext ctx = (AuthUserContext) request.getAttribute(AuthUserArgumentResolver.REQUEST_ATTR);
        assertThat(ctx).isNotNull();
        assertThat(ctx.userId()).isEqualTo(42L);
        assertThat(ctx.roles()).containsExactly("ADMIN", "TEACHER");
        assertThat(ctx.activeRole()).isEqualTo("TEACHER");
        assertThat(AuthContext.userId(request)).isEqualTo(42L);
        assertThat(AuthContext.roles(request)).containsExactly("TEACHER");

        interceptor.afterCompletion(request, new MockHttpServletResponse(), new Object(), null);
        assertThat(request.getAttribute(AuthUserArgumentResolver.REQUEST_ATTR)).isNull();
        assertThat(AuthContext.userId(request)).isNull();
        assertThat(AuthContext.roles(request)).isEmpty();
    }

    @Test
    void mockTokenUsableWhenEnabledAndBoundContextPresent() {
        JwtAuthInterceptor interceptor = new JwtAuthInterceptor(tokenProvider, true);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer mock.student.123");
        AuthContext.bind(request, 5L, "student", List.of("STUDENT"));

        assertThat(interceptor.preHandle(request, new MockHttpServletResponse(), new Object())).isTrue();

        AuthUserContext ctx = (AuthUserContext) request.getAttribute(AuthUserArgumentResolver.REQUEST_ATTR);
        assertThat(ctx.userId()).isEqualTo(5L);
        assertThat(ctx.activeRole()).isEqualTo("STUDENT");
        assertThat(ctx.roles()).containsExactly("STUDENT");
    }

    @Test
    void mockTokenRejectedWhenDisabled() {
        JwtAuthInterceptor interceptor = new JwtAuthInterceptor(tokenProvider, false);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer mock.student.123");
        AuthContext.bind(request, 5L, "student", List.of("STUDENT"));

        assertThatThrownBy(() -> interceptor.preHandle(request, new MockHttpServletResponse(), new Object()))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getCode())
                .isEqualTo(1003);
    }

    @Test
    void mockTokenWithoutBoundContextReturns1001() {
        JwtAuthInterceptor interceptor = new JwtAuthInterceptor(tokenProvider, true);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer mock.unknown.123");

        assertThatThrownBy(() -> interceptor.preHandle(request, new MockHttpServletResponse(), new Object()))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getCode())
                .isEqualTo(1001);
    }

    @Test
    void missingOrInvalidTokenRejected() {
        JwtAuthInterceptor interceptor = new JwtAuthInterceptor(tokenProvider, true);

        MockHttpServletRequest missing = new MockHttpServletRequest();
        assertThatThrownBy(() -> interceptor.preHandle(missing, new MockHttpServletResponse(), new Object()))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getCode())
                .isEqualTo(1001);

        MockHttpServletRequest invalid = new MockHttpServletRequest();
        invalid.addHeader("Authorization", "Bearer not-a-jwt");
        assertThatThrownBy(() -> interceptor.preHandle(invalid, new MockHttpServletResponse(), new Object()))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getCode())
                .isEqualTo(1003);
    }
}
