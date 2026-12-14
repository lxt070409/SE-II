package com.xilitai.user.vo;

import com.xilitai.user.model.User;

import java.time.LocalDateTime;
import java.util.List;

public record UserVO(Long userId, String loginName, String displayName, String userType,
                     String status, List<String> roles, LocalDateTime lastLoginAt,
                     LocalDateTime createdAt) {

    public static UserVO from(User user, List<String> roles) {
        return new UserVO(user.getUserId(), user.getLoginName(), user.getDisplayName(),
                user.getUserType(), user.getStatus(), roles, user.getLastLoginAt(), user.getCreatedAt());
    }
}