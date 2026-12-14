package com.xilitai.auth;

import com.xilitai.common.security.AuthUserContext;
import com.xilitai.common.web.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 认证接口（D 域，UC-24）。前缀 /auth，由全局 context-path=/api/v1 兜底。
 */
@RestController
@RequestMapping("/auth")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    /** 登录（operationId: auth.login）。 */
    @PostMapping("/login")
    public ApiResponse<LoginResult> login(@Valid @RequestBody LoginRequest request) {
        return ApiResponse.ok(authService.login(request));
    }

    /** 当前用户信息（operationId: auth.me）。 */
    @GetMapping("/me")
    public ApiResponse<AuthUser> me(AuthUserContext context) {
        return ApiResponse.ok(authService.currentUser(context.userId()));
    }

    /**
     * 退出登录（operationId: auth.logout）。无状态 JWT 下由前端销毁本地令牌，
     * 后端仅返回成功；会话超时与审计由日志层负责。
     */
    @PostMapping("/logout")
    public ApiResponse<Void> logout(AuthUserContext context) {
        return ApiResponse.ok();
    }
}
