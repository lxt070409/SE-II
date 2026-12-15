package com.xilitai.common.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;

/**
 * JWT 签发与解析（HS256）。
 *
 * <p>payload：sub（用户 ID 字符串）、roles（角色码列表）、activeRole（本次进入角色）、
 * exp（过期时间）。角色码与契约一致：ADMIN / ANNOTATOR / ADJUDICATOR / TEACHER / STUDENT。</p>
 *
 * <p>密钥经 {@code jwt.secret} 配置注入（环境变量覆盖），不入库、不进代码库。</p>
 */
@Component
public class JwtTokenProvider {

    private final SecretKey key;
    private final Duration ttl;

    public JwtTokenProvider(
            @Value("${jwt.secret:}") String secret,
            @Value("${jwt.ttl-hours:8}") long ttlHours) {
        String effective = (secret == null || secret.isBlank())
                ? "dev-only-change-me-0123456789abcdef0123456789abcdef"
                : secret;
        if (effective.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalArgumentException("jwt.secret 长度必须不少于 32 字节");
        }
        this.key = Keys.hmacShaKeyFor(effective.getBytes(StandardCharsets.UTF_8));
        this.ttl = Duration.ofHours(ttlHours);
    }

    /** 令牌有效期（秒），供登录结果 expiresAt 与 token exp 保持一致。 */
    public long ttlSeconds() {
        return ttl.getSeconds();
    }

    /** 签发令牌。 */
    public String createToken(long userId, List<String> roles, String activeRole) {
        Instant now = Instant.now();
        Instant exp = now.plus(ttl);
        return Jwts.builder()
                .subject(String.valueOf(userId))
                .claim("roles", roles)
                .claim("activeRole", activeRole)
                .issuedAt(Date.from(now))
                .expiration(Date.from(exp))
                .signWith(key, Jwts.SIG.HS256)
                .compact();
    }

    /**
     * 解析并校验令牌，返回 claims；非法或过期抛出 {@link JwtException}。
     */
    public Claims parseToken(String token) {
        return Jwts.parser()
                .verifyWith(key)
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }

    /** 提取用户 ID。 */
    public long userId(String token) {
        return Long.parseLong(parseToken(token).getSubject());
    }
}
