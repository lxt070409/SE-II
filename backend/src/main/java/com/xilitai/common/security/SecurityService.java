package com.xilitai.common.security;

import com.xilitai.common.web.BusinessException;
import com.xilitai.common.web.ErrorCode;
import org.springframework.stereotype.Component;

/**
 * 权限判定集中点（D 域，承接设计说明书 8.2 / 10.3）。
 *
 * <p>业务代码不得自行拼装角色判断，一律调用本类的断言方法。
 * 范围授权（任务/班级）由各域在断言角色后再按需校验，此处提供角色级断言。</p>
 */
@Component
public class SecurityService {

    /** 断言当前用户拥有指定角色，否则抛 1002。 */
    public void requireRole(AuthUserContext context, String roleCode) {
        if (context == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
        if (!context.hasRole(roleCode)) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
    }

    /** 断言已认证（非空上下文），否则抛 1001。 */
    public AuthUserContext requireAuthenticated(AuthUserContext context) {
        if (context == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
        return context;
    }
}
