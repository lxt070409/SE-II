package com.xilitai.user.service;

import com.xilitai.common.web.BusinessException;
import com.xilitai.common.web.ErrorCode;
import com.xilitai.common.web.PageVO;
import com.xilitai.user.dto.UserRequests;
import com.xilitai.user.mapper.UserMapper;
import com.xilitai.user.model.User;
import com.xilitai.user.model.UserRoleRow;
import com.xilitai.user.vo.UserVO;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class UserService {

    public static final Set<String> ROLE_CODES = Set.of("ADMIN", "ANNOTATOR", "ADJUDICATOR", "TEACHER", "STUDENT");

    private final UserMapper userMapper;

    public UserService(UserMapper userMapper) {
        this.userMapper = userMapper;
    }

    public PageVO<UserVO> list(String roleCode, String status, String keyword, Integer page, Integer size) {
        int p = normalizePage(page);
        int s = normalizeSize(size);
        String role = blankToNull(roleCode);
        if (role != null && !ROLE_CODES.contains(role)) {
            throw new BusinessException(ErrorCode.ROLE_INVALID);
        }
        List<User> users = userMapper.list(role, blankToNull(status), blankToNull(keyword), (p - 1) * s, s);
        long total = userMapper.count(role, blankToNull(status), blankToNull(keyword));
        Map<Long, List<String>> roles = new HashMap<>();
        List<Long> ids = users.stream().map(User::getUserId).toList();
        if (!ids.isEmpty()) {
            for (UserRoleRow row : userMapper.listRolesByUserIds(ids)) {
                roles.computeIfAbsent(row.getUserId(), k -> new ArrayList<>()).add(row.getRoleCode());
            }
        }
        List<UserVO> items = users.stream()
                .map(u -> UserVO.from(u, roles.getOrDefault(u.getUserId(), List.of())))
                .toList();
        return new PageVO<>(items, total, p, s);
    }

    @Transactional(rollbackFor = Exception.class)
    public UserVO create(UserRequests.Create req) {
        String loginName = req.loginName().trim();
        if (userMapper.countByLoginName(loginName) > 0) {
            throw new BusinessException(ErrorCode.DUPLICATE_LOGIN_NAME);
        }
        Set<String> roleCodes = new LinkedHashSet<>();
        for (String raw : req.roleCodes()) {
            String code = raw == null ? "" : raw.trim();
            if (!ROLE_CODES.contains(code)) {
                throw new BusinessException(ErrorCode.ROLE_INVALID, "角色码不合法：" + code);
            }
            roleCodes.add(code);
        }
        if (roleCodes.isEmpty()) {
            throw new BusinessException(ErrorCode.ROLE_INVALID, "至少需要一个角色");
        }
        User user = new User();
        user.setLoginName(loginName);
        user.setDisplayName(req.displayName().trim());
        user.setUserType(req.userType());
        user.setStatus("ACTIVE");
        try {
            userMapper.insert(user);
            // 初始口令由 D 的认证域在 M1 接入凭证表时落库；A 域 M1 不新增凭证字段。
            userMapper.batchInsertRoles(user.getUserId(), new ArrayList<>(roleCodes), null);
        } catch (DuplicateKeyException ex) {
            throw new BusinessException(ErrorCode.DUPLICATE_LOGIN_NAME);
        }
        return reload(user.getUserId());
    }

    public UserVO updateStatus(Long userId, UserRequests.Status req, Long operatorId) {
        User user = userMapper.findById(userId);
        if (user == null) {
            throw new BusinessException(ErrorCode.USER_NOT_FOUND);
        }
        if (userId.equals(operatorId) && "DISABLED".equals(req.status())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "不能停用当前登录账号");
        }
        userMapper.updateStatus(userId, req.status());
        return reload(userId);
    }

    public UserVO getById(Long userId) {
        return reload(userId);
    }

    private UserVO reload(Long userId) {
        User user = userMapper.findById(userId);
        if (user == null) {
            throw new BusinessException(ErrorCode.USER_NOT_FOUND);
        }
        List<String> roles = userMapper.listRolesByUserId(userId).stream()
                .map(UserRoleRow::getRoleCode).toList();
        return UserVO.from(user, roles);
    }

    private static int normalizePage(Integer page) {
        return page == null || page < 1 ? 1 : page;
    }

    private static int normalizeSize(Integer size) {
        if (size == null || size < 1) {
            return 20;
        }
        return Math.min(size, 100);
    }

    private static String blankToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}