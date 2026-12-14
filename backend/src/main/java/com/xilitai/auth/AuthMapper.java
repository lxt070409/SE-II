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

    /** 取用户口令散列。 */
    String findPasswordHash(@Param("userId") long userId);

    /** 取用户当前有效角色码（revoked_at 为空）。 */
    List<String> findActiveRoles(@Param("userId") long userId);

    /** 更新最近登录时间。 */
    int updateLastLoginAt(@Param("userId") long userId, @Param("at") OffsetDateTime at);

    /** 用户行（sys_user 部分字段）。 */
    record UserRow(long userId, String loginName, String displayName, String userType, String status) {
    }
}
