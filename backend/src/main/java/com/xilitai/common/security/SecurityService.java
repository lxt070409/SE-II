package com.xilitai.common.security;

import com.xilitai.common.web.BusinessException;
import com.xilitai.common.web.ErrorCode;
import org.springframework.stereotype.Component;

/**
 * 权限判定集中点（D 域，承接设计说明书 8.2 / 10.3）。
 *
 * <p>业务代码不得自行拼装角色判断，一律调用本类的断言方法。
 * 角色断言按当前会话的激活角色（activeRole）进行：多角色账号同一会话只激活一个身份，
 * 其余角色数据互不可见（设计 8.1）。范围授权（任务/班级）由各域在断言角色后再按需校验。</p>
 */
@Component
public class SecurityService {

    /** 断言当前会话的激活角色为指定角色，否则抛 1002。 */
    public void requireRole(AuthUserContext context, String roleCode) {
        if (context == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
        if (!roleCode.equals(context.activeRole())) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
    }

    /** 断言当前会话的激活角色属于给定集合，否则抛 1002。 */
    public void requireAnyRole(AuthUserContext context, String... roleCodes) {
        if (context == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
        for (String roleCode : roleCodes) {
            if (roleCode.equals(context.activeRole())) {
                return;
            }
        }
        throw new BusinessException(ErrorCode.FORBIDDEN);
    }

    /** 断言已认证（非空上下文），否则抛 1001。 */
    public AuthUserContext requireAuthenticated(AuthUserContext context) {
        if (context == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
        return context;
    }
}
