package com.xilitai.user.controller;

import com.xilitai.common.web.ApiResponse;
import com.xilitai.common.web.AuthContext;
import com.xilitai.common.web.BusinessException;
import com.xilitai.common.web.ErrorCode;
import com.xilitai.common.web.PageVO;
import com.xilitai.user.dto.UserRequests;
import com.xilitai.user.service.UserService;
import com.xilitai.user.vo.UserVO;
import jakarta.servlet.http.HttpServletRequest;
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

    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    @GetMapping
    public ApiResponse<PageVO<UserVO>> list(@RequestParam(required = false) String roleCode,
                                            @RequestParam(required = false) String status,
                                            @RequestParam(required = false) String keyword,
                                            @RequestParam(defaultValue = "1") Integer page,
                                            @RequestParam(defaultValue = "20") Integer size,
                                            HttpServletRequest http) {
        requireAdmin(http);
        return ApiResponse.ok(userService.list(roleCode, status, keyword, page, size));
    }

    @PostMapping
    public ApiResponse<UserVO> create(@Valid @RequestBody UserRequests.Create req, HttpServletRequest http) {
        requireAdmin(http);
        return ApiResponse.ok(userService.create(req));
    }

    @PatchMapping("/{userId}/status")
    public ApiResponse<UserVO> updateStatus(@PathVariable Long userId,
                                            @Valid @RequestBody UserRequests.Status req,
                                            HttpServletRequest http) {
        Long operatorId = requireAdmin(http);
        return ApiResponse.ok(userService.updateStatus(userId, req, operatorId));
    }

    private static Long requireAdmin(HttpServletRequest request) {
        Long userId = AuthContext.requireUserId(request);
        if (!AuthContext.roles(request).contains("ADMIN")) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        return userId;
    }
}