package com.xilitai.auth;

import java.time.OffsetDateTime;

/** 登录结果（对齐 openapi LoginResult）。 */
public record LoginResult(
        String token,
        OffsetDateTime expiresAt,
        String activeRole,
        AuthUser user) {
}
