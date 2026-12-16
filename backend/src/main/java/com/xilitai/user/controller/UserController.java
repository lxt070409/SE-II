package com.xilitai.user.controller;

import com.xilitai.common.security.AuthUserContext;
import com.xilitai.common.security.SecurityService;
import com.xilitai.common.web.ApiResponse;
import com.xilitai.common.web.PageVO;
import com.xilitai.user.dto.UserRequests;
import com.xilitai.user.service.UserService;
import com.xilitai.user.vo.UserVO;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/users")
public class UserController {

    private static final String ROLE_ADMIN = "ADMIN";

    private final UserService userService;
    private final SecurityService securityService;

    public UserController(UserService userService, SecurityService securityService) {
        this.userService = userService;
        this.securityService = securityService;
    }

    @GetMapping
    public ApiResponse<PageVO<UserVO>> list(@RequestParam(required = false) String roleCode,
                                            @RequestParam(required = false) String status,
                                            @RequestParam(required = false) String keyword,
                                            @RequestParam(defaultValue = "1") Integer page,
                                            @RequestParam(defaultValue = "20") Integer size,
                                            AuthUserContext context) {
        requireAdmin(context);
        return ApiResponse.ok(userService.list(roleCode, status, keyword, page, size));
    }

    @PostMapping
    public ApiResponse<UserVO> create(@Valid @RequestBody UserRequests.Create req, AuthUserContext context) {
        requireAdmin(context);
        return ApiResponse.ok(userService.create(req));
    }

    @PatchMapping("/{userId}/status")
    public ApiResponse<UserVO> updateStatus(@PathVariable Long userId,
                                            @Valid @RequestBody UserRequests.Status req,
                                            AuthUserContext context) {
        Long operatorId = requireAdmin(context);
        return ApiResponse.ok(userService.updateStatus(userId, req, operatorId));
    }

    /** 管理端断言：一律走 D 域权限集中点，按本次会话的激活角色判定（设计 8.1）。 */
    private Long requireAdmin(AuthUserContext context) {
        securityService.requireRole(context, ROLE_ADMIN);
        return context.userId();
    }
}