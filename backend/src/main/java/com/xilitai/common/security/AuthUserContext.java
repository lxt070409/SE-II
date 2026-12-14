package com.xilitai.common.security;

/**
 * 认证上下文：由 JWT 解析而来，供 Controller 通过 {@link CurrentUser} 注入。
 *
 * @param userId     用户 ID
 * @param roles      角色码列表（并集，如 ADMIN/ANNOTATOR/ADJUDICATOR/TEACHER/STUDENT）
 * @param activeRole 本次会话进入的角色码
 */
public record AuthUserContext(long userId, java.util.List<String> roles, String activeRole) {

    public boolean hasRole(String roleCode) {
        return roles != null && roles.contains(roleCode);
    }
}
