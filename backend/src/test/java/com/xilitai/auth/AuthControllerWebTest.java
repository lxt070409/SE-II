package com.xilitai.auth;

import com.xilitai.common.security.AuthUserArgumentResolver;
import com.xilitai.common.security.JwtAuthInterceptor;
import com.xilitai.common.security.JwtTokenProvider;
import com.xilitai.common.web.GlobalExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.OffsetDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 认证接口 Web 层测试（standalone，不加载 Spring 上下文）。
 */
class AuthControllerWebTest {

    private final AuthService authService = mock(AuthService.class);

    private static final JwtTokenProvider TOKEN_PROVIDER =
            new JwtTokenProvider("test-secret-0123456789abcdef0123456789abcdef", 8);

    private MockMvc mockMvc() {
        return mockMvc(false);
    }

    private MockMvc mockMvc(boolean withAuthInterceptor) {
        var builder = MockMvcBuilders.standaloneSetup(new AuthController(authService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .setMessageConverters(new MappingJackson2HttpMessageConverter());
        if (withAuthInterceptor) {
            builder.addInterceptors(new JwtAuthInterceptor(TOKEN_PROVIDER, true))
                    .setCustomArgumentResolvers(new AuthUserArgumentResolver());
        }
        return builder.build();
    }

    @Test
    void loginReturnsToken() throws Exception {
        when(authService.login(any())).thenReturn(
                new LoginResult("jwt.token", OffsetDateTime.now(), "TEACHER",
                        new AuthUser(4L, "teacher", "教师", "T", List.of("TEACHER"))));

        mockMvc().perform(post("/auth/login")
                        .contentType("application/json")
                        .content("{\"loginName\":\"teacher\",\"password\":\"correct-pass\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.token").value("jwt.token"))
                .andExpect(jsonPath("$.data.expiresAt").isNotEmpty())
                .andExpect(jsonPath("$.data.activeRole").value("TEACHER"))
                .andExpect(jsonPath("$.data.user.userId").value(4))
                .andExpect(jsonPath("$.data.user.loginName").value("teacher"))
                .andExpect(jsonPath("$.data.user.displayName").value("教师"))
                .andExpect(jsonPath("$.data.user.userType").value("T"))
                .andExpect(jsonPath("$.data.user.roles[0]").value("TEACHER"));
    }

    @Test
    void meReturnsCurrentUserForValidJwt() throws Exception {
        String token = TOKEN_PROVIDER.createToken(4L, List.of("TEACHER"), "TEACHER");
        when(authService.currentUser(4L)).thenReturn(
                new AuthUser(4L, "teacher", "教师", "T", List.of("TEACHER")));

        mockMvc(true).perform(get("/auth/me")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.userId").value(4))
                .andExpect(jsonPath("$.data.loginName").value("teacher"))
                .andExpect(jsonPath("$.data.displayName").value("教师"))
                .andExpect(jsonPath("$.data.userType").value("T"))
                .andExpect(jsonPath("$.data.roles[0]").value("TEACHER"));
    }

    @Test
    void loginMissingFieldsReturnsValidationError() throws Exception {
        mockMvc().perform(post("/auth/login")
                        .contentType("application/json")
                        .content("{\"loginName\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(9002));
    }
}
