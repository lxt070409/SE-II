package com.xilitai.auth;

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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 认证接口 Web 层测试（standalone，不加载 Spring 上下文）。
 */
class AuthControllerWebTest {

    private final AuthService authService = mock(AuthService.class);

    private MockMvc mockMvc() {
        return MockMvcBuilders.standaloneSetup(new AuthController(authService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .setMessageConverters(new MappingJackson2HttpMessageConverter())
                .build();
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
                .andExpect(jsonPath("$.data.activeRole").value("TEACHER"))
                .andExpect(jsonPath("$.data.user.loginName").value("teacher"));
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
