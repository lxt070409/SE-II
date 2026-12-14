package com.xilitai.auth;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 认证数据访问（D 域）。跨聚合只读 sys_user / sys_user_role / sys_user_credential。
 */
@Mapper
public interface AuthMapper {

    /** 按登录名取用户行。 */
    UserRow findUserByLoginName(@Param("loginName") String loginName);

    /** 按用户 ID 取用户行。 */
    UserRow findUserById(@Param("userId") long userId);

    /** 取用户凭证（口令散列与登录失败锁定状态）。 */
    CredentialRow findCredential(@Param("userId") long userId);

    /** 取用户当前有效角色码（revoked_at 为空）。 */
    List<String> findActiveRoles(@Param("userId") long userId);

    /** 更新最近登录时间。 */
    int updateLastLoginAt(@Param("userId") long userId, @Param("at") OffsetDateTime at);

    /** 记录一次登录失败并设置锁定截止时间。 */
    int updateLoginFailure(@Param("userId") long userId,
                           @Param("failedAttempts") int failedAttempts,
                           @Param("lockedUntil") OffsetDateTime lockedUntil);

    /** 登录成功后清零失败计数与锁定时间。 */
    int resetLoginFailure(@Param("userId") long userId);

    /** 用户行（sys_user 部分字段）。 */
    record UserRow(long userId, String loginName, String displayName, String userType, String status) {
    }

    /** 凭证行（sys_user_credential）。 */
    record CredentialRow(String passwordHash, int failedLoginAttempts, OffsetDateTime lockedUntil) {
    }
}
