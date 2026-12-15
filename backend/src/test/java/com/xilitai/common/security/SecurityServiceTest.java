package com.xilitai.common.security;

import com.xilitai.common.web.BusinessException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SecurityServiceTest {

    private final SecurityService securityService = new SecurityService();

    @Test
    void requireRoleChecksActiveRoleNotRolesUnion() {
        AuthUserContext context = new AuthUserContext(9L, List.of("ADMIN", "TEACHER"), "TEACHER");

        securityService.requireRole(context, "TEACHER");
        assertThatThrownBy(() -> securityService.requireRole(context, "ADMIN"))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getCode())
                .isEqualTo(1002);
    }

    @Test
    void requireAnyRoleAllowsActiveRoleOnly() {
        AuthUserContext context = new AuthUserContext(5L, List.of("STUDENT", "TEACHER"), "STUDENT");

        securityService.requireAnyRole(context, "TEACHER", "STUDENT");
        assertThatThrownBy(() -> securityService.requireAnyRole(context, "TEACHER"))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getCode())
                .isEqualTo(1002);
    }

    @Test
    void nullContextReturns1001() {
        assertThatThrownBy(() -> securityService.requireRole(null, "TEACHER"))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getCode())
                .isEqualTo(1001);
        assertThat(securityService.requireAuthenticated(new AuthUserContext(1L, List.of(), null)).userId())
                .isEqualTo(1L);
    }
}
