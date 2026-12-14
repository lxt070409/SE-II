package com.xilitai.user.mapper;

import com.xilitai.user.model.User;
import com.xilitai.user.model.UserRoleRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface UserMapper {

    List<User> list(@Param("roleCode") String roleCode, @Param("status") String status,
                    @Param("keyword") String keyword, @Param("offset") int offset, @Param("size") int size);

    long count(@Param("roleCode") String roleCode, @Param("status") String status,
               @Param("keyword") String keyword);

    User findById(@Param("userId") Long userId);

    User findByLoginName(@Param("loginName") String loginName);

    int insert(User user);

    int updateStatus(@Param("userId") Long userId, @Param("status") String status);

    long countByLoginName(@Param("loginName") String loginName);

    List<UserRoleRow> listRolesByUserId(@Param("userId") Long userId);

    List<UserRoleRow> listRolesByUserIds(@Param("userIds") List<Long> userIds);

    int batchInsertRoles(@Param("userId") Long userId, @Param("roleCodes") List<String> roleCodes,
                         @Param("grantedBy") Long grantedBy);

    long countActiveRole(@Param("userId") Long userId, @Param("roleCode") String roleCode);
}