package com.xilitai.common.security;

import io.jsonwebtoken.Claims;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class JwtTokenProviderTest {

    private static final String SECRET = "test-secret-0123456789abcdef0123456789abcdef";

    @Test
    void roundTripKeepsSubjectRolesAndActiveRole() {
        JwtTokenProvider provider = new JwtTokenProvider(SECRET, 8);
        String token = provider.createToken(42L, List.of("ADMIN", "TEACHER"), "TEACHER");

        Claims claims = provider.parseToken(token);

        assertThat(claims.getSubject()).isEqualTo("42");
        assertThat(claims.get("roles", List.class)).containsExactly("ADMIN", "TEACHER");
        assertThat(claims.get("activeRole", String.class)).isEqualTo("TEACHER");
        assertThat(provider.userId(token)).isEqualTo(42L);
    }

    @Test
    void shortSecretIsRejected() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> new JwtTokenProvider("short", 8))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
