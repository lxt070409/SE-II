package com.xilitai.auth;

import com.xilitai.common.security.JwtTokenProvider;
import com.xilitai.common.web.BusinessException;
import com.xilitai.common.web.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuthServiceTest {

    private AuthMapper authMapper;
    private AuthService authService;
    private PasswordEncoder passwordEncoder;

    @BeforeEach
    void setUp() {
        authMapper = mock(AuthMapper.class);
        JwtTokenProvider tokenProvider =
                new JwtTokenProvider("test-secret-0123456789abcdef0123456789abcdef", 8);
        passwordEncoder = new BCryptPasswordEncoder();
        authService = new AuthService(authMapper, tokenProvider, passwordEncoder);
    }

    private static final String HASH = new BCryptPasswordEncoder().encode("correct-pass");

    @Test
    void loginSuccessReturnsTokenAndResolvesPrimaryRole() {
        when(authMapper.findUserByLoginName("teacher"))
                .thenReturn(new AuthMapper.UserRow(4L, "teacher", "教师", "T", "ACTIVE"));
        when(authMapper.findPasswordHash(4L)).thenReturn(HASH);
        when(authMapper.findActiveRoles(4L)).thenReturn(List.of("TEACHER"));

        LoginResult result = authService.login(new LoginRequest("teacher", "correct-pass", null));

        assertThat(result.activeRole()).isEqualTo("TEACHER");
        assertThat(result.user().userId()).isEqualTo(4L);
        assertThat(result.user().roles()).containsExactly("TEACHER");
        assertThat(result.token()).isNotBlank();
        assertThat(result.expiresAt()).isNotNull();
        verify(authMapper).updateLastLoginAt(org.mockito.ArgumentMatchers.eq(4L),
                org.mockito.ArgumentMatchers.any());
    }

    @Test
    void loginWrongPasswordThrowsUnifiedFailure() {
        when(authMapper.findUserByLoginName("teacher"))
                .thenReturn(new AuthMapper.UserRow(4L, "teacher", "教师", "T", "ACTIVE"));
        when(authMapper.findPasswordHash(4L)).thenReturn(HASH);

        assertThatThrownBy(() -> authService.login(new LoginRequest("teacher", "wrong-pass", null)))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.LOGIN_FAILED);
    }

    @Test
    void loginUnknownUserThrowsUnifiedFailure() {
        when(authMapper.findUserByLoginName("nobody")).thenReturn(null);

        assertThatThrownBy(() -> authService.login(new LoginRequest("nobody", "whatever-pass", null)))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.LOGIN_FAILED);
    }

    @Test
    void loginLockedAccountRejects() {
        when(authMapper.findUserByLoginName("teacher"))
                .thenReturn(new AuthMapper.UserRow(4L, "teacher", "教师", "T", "LOCKED"));

        assertThatThrownBy(() -> authService.login(new LoginRequest("teacher", "correct-pass", null)))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.ACCOUNT_LOCKED);
        verify(authMapper, never()).updateLastLoginAt(anyLong(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    void loginMultiRoleSelectsRequestedRole() {
        when(authMapper.findUserByLoginName("dual"))
                .thenReturn(new AuthMapper.UserRow(9L, "dual", "多角色", "T", "ACTIVE"));
        when(authMapper.findPasswordHash(9L)).thenReturn(HASH);
        when(authMapper.findActiveRoles(9L)).thenReturn(List.of("TEACHER", "STUDENT"));

        LoginResult result = authService.login(new LoginRequest("dual", "correct-pass", "STUDENT"));

        assertThat(result.activeRole()).isEqualTo("STUDENT");
        assertThat(result.user().roles()).containsExactly("TEACHER", "STUDENT");
    }

    @Test
    void loginRequestedRoleNotGrantedRejects() {
        when(authMapper.findUserByLoginName("teacher"))
                .thenReturn(new AuthMapper.UserRow(4L, "teacher", "教师", "T", "ACTIVE"));
        when(authMapper.findPasswordHash(4L)).thenReturn(HASH);
        when(authMapper.findActiveRoles(4L)).thenReturn(List.of("TEACHER"));

        assertThatThrownBy(() -> authService.login(new LoginRequest("teacher", "correct-pass", "ADMIN")))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.FORBIDDEN);
    }
}
