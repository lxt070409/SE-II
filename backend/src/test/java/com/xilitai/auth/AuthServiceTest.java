package com.xilitai.auth;

import com.xilitai.common.security.JwtTokenProvider;
import com.xilitai.common.web.BusinessException;
import com.xilitai.common.web.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.OffsetDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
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
    private static final String UNIFIED_ERROR = "账号或口令错误，或账号已锁定";

    private AuthMapper.CredentialRow credential(int failedAttempts, OffsetDateTime lockedUntil) {
        return new AuthMapper.CredentialRow(HASH, failedAttempts, lockedUntil);
    }

    @Test
    void loginSuccessReturnsTokenAndResolvesPrimaryRole() {
        when(authMapper.findUserByLoginName("teacher"))
                .thenReturn(new AuthMapper.UserRow(4L, "teacher", "教师", "T", "ACTIVE"));
        when(authMapper.findCredential(4L)).thenReturn(credential(0, null));
        when(authMapper.findActiveRoles(4L)).thenReturn(List.of("TEACHER"));

        LoginResult result = authService.login(new LoginRequest("teacher", "correct-pass", null));

        assertThat(result.activeRole()).isEqualTo("TEACHER");
        assertThat(result.user().userId()).isEqualTo(4L);
        assertThat(result.user().displayName()).isEqualTo("教师");
        assertThat(result.user().userType()).isEqualTo("T");
        assertThat(result.user().roles()).containsExactly("TEACHER");
        assertThat(result.token()).isNotBlank();
        assertThat(result.expiresAt()).isNotNull();
        verify(authMapper).resetLoginFailure(4L);
        verify(authMapper).updateLastLoginAt(eq(4L), any());
    }

    @Test
    void loginWrongPasswordThrowsUnifiedFailureAndIncrementsAttempts() {
        when(authMapper.findUserByLoginName("teacher"))
                .thenReturn(new AuthMapper.UserRow(4L, "teacher", "教师", "T", "ACTIVE"));
        when(authMapper.findCredential(4L)).thenReturn(credential(0, null));

        assertThatThrownBy(() -> authService.login(new LoginRequest("teacher", "wrong-pass", null)))
                .isInstanceOf(BusinessException.class)
                .hasMessage(UNIFIED_ERROR)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.LOGIN_FAILED);
        verify(authMapper).updateLoginFailure(eq(4L), eq(1), isNull());
        verify(authMapper, never()).resetLoginFailure(anyLong());
    }

    @Test
    void loginFifthFailureLocksFor15Minutes() {
        when(authMapper.findUserByLoginName("teacher"))
                .thenReturn(new AuthMapper.UserRow(4L, "teacher", "教师", "T", "ACTIVE"));
        when(authMapper.findCredential(4L)).thenReturn(credential(4, null));
        OffsetDateTime before = OffsetDateTime.now();

        assertThatThrownBy(() -> authService.login(new LoginRequest("teacher", "wrong-pass", null)))
                .isInstanceOf(BusinessException.class)
                .hasMessage(UNIFIED_ERROR)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.LOGIN_FAILED);

        OffsetDateTime after = OffsetDateTime.now();
        verify(authMapper).updateLoginFailure(eq(4L), eq(0), argThat(lockedUntil ->
                lockedUntil != null
                        && !lockedUntil.isBefore(before.plusMinutes(15))
                        && !lockedUntil.isAfter(after.plusMinutes(15))));
    }

    @Test
    void loginLockedUntilRejectsEvenWithCorrectPassword() {
        when(authMapper.findUserByLoginName("teacher"))
                .thenReturn(new AuthMapper.UserRow(4L, "teacher", "教师", "T", "ACTIVE"));
        when(authMapper.findCredential(4L))
                .thenReturn(credential(0, OffsetDateTime.now().plusMinutes(5)));

        assertThatThrownBy(() -> authService.login(new LoginRequest("teacher", "correct-pass", null)))
                .isInstanceOf(BusinessException.class)
                .hasMessage(UNIFIED_ERROR)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.ACCOUNT_LOCKED);
        verify(authMapper, never()).updateLoginFailure(anyLong(), anyInt(), any());
        verify(authMapper, never()).resetLoginFailure(anyLong());
        verify(authMapper, never()).updateLastLoginAt(anyLong(), any());
    }

    @Test
    void loginUnknownUserThrowsUnifiedFailure() {
        when(authMapper.findUserByLoginName("nobody")).thenReturn(null);

        assertThatThrownBy(() -> authService.login(new LoginRequest("nobody", "whatever-pass", null)))
                .isInstanceOf(BusinessException.class)
                .hasMessage(UNIFIED_ERROR)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.LOGIN_FAILED);
    }

    @Test
    void loginLockedAccountRejects() {
        when(authMapper.findUserByLoginName("teacher"))
                .thenReturn(new AuthMapper.UserRow(4L, "teacher", "教师", "T", "LOCKED"));

        assertThatThrownBy(() -> authService.login(new LoginRequest("teacher", "correct-pass", null)))
                .isInstanceOf(BusinessException.class)
                .hasMessage(UNIFIED_ERROR)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.ACCOUNT_LOCKED);
        verify(authMapper, never()).updateLastLoginAt(anyLong(), any());
    }

    @Test
    void loginMultiRoleSelectsRequestedRole() {
        when(authMapper.findUserByLoginName("dual"))
                .thenReturn(new AuthMapper.UserRow(9L, "dual", "多角色", "T", "ACTIVE"));
        when(authMapper.findCredential(9L)).thenReturn(credential(0, null));
        when(authMapper.findActiveRoles(9L)).thenReturn(List.of("TEACHER", "STUDENT"));

        LoginResult result = authService.login(new LoginRequest("dual", "correct-pass", "STUDENT"));

        assertThat(result.activeRole()).isEqualTo("STUDENT");
        assertThat(result.user().roles()).containsExactly("TEACHER", "STUDENT");
    }

    @Test
    void loginRequestedRoleNotGrantedRejects() {
        when(authMapper.findUserByLoginName("teacher"))
                .thenReturn(new AuthMapper.UserRow(4L, "teacher", "教师", "T", "ACTIVE"));
        when(authMapper.findCredential(4L)).thenReturn(credential(0, null));
        when(authMapper.findActiveRoles(4L)).thenReturn(List.of("TEACHER"));

        assertThatThrownBy(() -> authService.login(new LoginRequest("teacher", "correct-pass", "ADMIN")))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.FORBIDDEN);
    }
}
