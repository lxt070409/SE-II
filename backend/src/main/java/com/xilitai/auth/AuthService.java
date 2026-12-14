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
 * <p>规则（承接 BR-D26~D30）：登录只做身份认证与会话建立；认证失败统一提示，
 * 不区分「账号不存在」与「口令错误」，防账号枚举；账号锁定拒绝登录；角色由分配决定，
 * 登录不得自行提升；多角色账号须指定本次进入角色。</p>
 */
@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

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
        AuthMapper.UserRow user = authMapper.findUserByLoginName(request.loginName());
        if (user == null) {
            throw loginFailed();
        }
        if ("LOCKED".equals(user.status())) {
            throw new BusinessException(ErrorCode.ACCOUNT_LOCKED);
        }
        if ("DISABLED".equals(user.status())) {
            throw loginFailed();
        }

        String passwordHash = authMapper.findPasswordHash(user.userId());
        // 无凭证或口令不匹配，统一返回「登录失败」，不暴露具体原因
        if (passwordHash == null || !passwordEncoder.matches(request.password(), passwordHash)) {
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

        String token = tokenProvider.createToken(user.userId(), roles, activeRole);
        OffsetDateTime now = OffsetDateTime.now(ZONE);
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

    /** 统一登录失败异常。 */
    private BusinessException loginFailed() {
        return new BusinessException(ErrorCode.LOGIN_FAILED, "账号或口令不正确");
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
