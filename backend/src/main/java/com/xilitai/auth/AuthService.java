package com.xilitai.auth;

import com.xilitai.common.security.JwtTokenProvider;
import com.xilitai.common.web.BusinessException;
import com.xilitai.common.web.ErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;

/**
 * 认证服务（D 域，UC-24）。
 *
 * <p>规则（承接 BR-D26~D30 与设计说明书 8.1）：登录只做身份认证与会话建立；认证失败统一提示，
 * 不区分「账号不存在」与「口令错误」，防账号枚举；连续 5 次失败锁定 15 分钟，成功登录清零计数；
 * 锁定期间即使口令正确也拒绝；账号锁定拒绝登录；角色由分配决定，登录不得自行提升；
 * 多角色账号须指定本次进入角色。</p>
 */
@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final String UNIFIED_LOGIN_ERROR = "账号或口令错误，或账号已锁定";
    private static final int MAX_FAILED_ATTEMPTS = 5;
    private static final int LOCK_MINUTES = 15;

    /** user_type 到主角色码的映射。 */
    private static final java.util.Map<String, String> TYPE_TO_ROLE = java.util.Map.of(
            "A", "ADMIN", "N", "ANNOTATOR", "J", "ADJUDICATOR", "T", "TEACHER", "S", "STUDENT");

    private final AuthMapper authMapper;
    private final JwtTokenProvider tokenProvider;
    private final PasswordEncoder passwordEncoder;

    public AuthService(AuthMapper authMapper, JwtTokenProvider tokenProvider, PasswordEncoder passwordEncoder) {
        this.authMapper = authMapper;
        this.tokenProvider = tokenProvider;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional
    public LoginResult login(LoginRequest request) {
        OffsetDateTime now = OffsetDateTime.now(ZONE);
        AuthMapper.UserRow user = authMapper.findUserByLoginName(request.loginName());
        if (user == null) {
            throw loginFailed();
        }
        if ("LOCKED".equals(user.status())) {
            throw lockedFailure();
        }
        if ("DISABLED".equals(user.status())) {
            throw loginFailed();
        }

        AuthMapper.CredentialRow credential = authMapper.findCredential(user.userId());
        if (credential != null && credential.lockedUntil() != null
                && credential.lockedUntil().isAfter(now)) {
            throw lockedFailure();
        }

        // 无凭证或口令不匹配，统一返回失败文案，不暴露具体原因；并累计失败次数
        if (credential == null || credential.passwordHash() == null
                || !passwordEncoder.matches(request.password(), credential.passwordHash())) {
            recordLoginFailure(user.userId(), credential, now);
            throw loginFailed();
        }

        List<String> roles = authMapper.findActiveRoles(user.userId());
        if (roles == null || roles.isEmpty()) {
            // 角色已被收回：拒绝登录（BR-D29，登录不得自行提升）
            throw new BusinessException(ErrorCode.FORBIDDEN, "账号暂无可进入的角色，请联系管理员");
        }

        String activeRole = resolveActiveRole(request.roleCode(), user.userType(), roles);
        if (activeRole == null || !roles.contains(activeRole)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "指定的角色不在本人授权范围内");
        }

        authMapper.resetLoginFailure(user.userId());
        String token = tokenProvider.createToken(user.userId(), roles, activeRole);
        authMapper.updateLastLoginAt(user.userId(), now);

        log.info("用户登录成功 userId={} activeRole={}", user.userId(), activeRole);

        AuthUser authUser = new AuthUser(user.userId(), user.loginName(), user.displayName(),
                user.userType(), roles);
        long ttlSeconds = 8L * 3600;
        return new LoginResult(token, now.plusSeconds(ttlSeconds), activeRole, authUser);
    }

    public AuthUser currentUser(long userId) {
        AuthMapper.UserRow user = authMapper.findUserById(userId);
        if (user == null) {
            throw new BusinessException(ErrorCode.USER_NOT_FOUND);
        }
        List<String> roles = authMapper.findActiveRoles(userId);
        return new AuthUser(user.userId(), user.loginName(), user.displayName(),
                user.userType(), roles == null ? List.of() : roles);
    }

    private void recordLoginFailure(long userId, AuthMapper.CredentialRow credential, OffsetDateTime now) {
        if (credential == null) {
            return;
        }
        int failed = credential.failedLoginAttempts() + 1;
        if (failed >= MAX_FAILED_ATTEMPTS) {
            OffsetDateTime lockedUntil = now.plusMinutes(LOCK_MINUTES);
            authMapper.updateLoginFailure(userId, 0, lockedUntil);
            log.warn("账号连续登录失败达到阈值已锁定 userId={} lockedUntil={}", userId, lockedUntil);
        } else {
            authMapper.updateLoginFailure(userId, failed, null);
        }
    }

    /** 统一登录失败异常。 */
    private BusinessException loginFailed() {
        return new BusinessException(ErrorCode.LOGIN_FAILED, UNIFIED_LOGIN_ERROR);
    }

    /** 锁定状态统一提示（错误码沿用 1005，文案不区分口令错误与锁定）。 */
    private BusinessException lockedFailure() {
        return new BusinessException(ErrorCode.ACCOUNT_LOCKED, UNIFIED_LOGIN_ERROR);
    }

    /**
     * 解析本次进入角色：优先使用请求指定的 roleCode（须在授权内）；
     * 否则取 user_type 对应主角色，主角色不在授权内时取第一个授权角色。
     */
    private String resolveActiveRole(String requested, String userType, List<String> roles) {
        if (requested != null && !requested.isBlank()) {
            return roles.contains(requested) ? requested : null;
        }
        String primary = TYPE_TO_ROLE.get(userType);
        if (primary != null && roles.contains(primary)) {
            return primary;
        }
        return roles.isEmpty() ? null : roles.get(0);
    }
}
