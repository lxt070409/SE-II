package com.xilitai.auth;

import java.util.List;

/** 登录成功返回的用户信息（对齐 openapi AuthUser）。 */
public record AuthUser(
        long userId,
        String loginName,
        String displayName,
        String userType,
        List<String> roles) {
}
