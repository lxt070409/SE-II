package com.xilitai.user.service;

import com.xilitai.common.web.BusinessException;
import com.xilitai.common.web.ErrorCode;
import com.xilitai.common.web.PageVO;
import com.xilitai.user.dto.UserRequests;
import com.xilitai.user.mapper.UserMapper;
import com.xilitai.user.model.User;
import com.xilitai.user.model.UserRoleRow;
import com.xilitai.user.vo.UserVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** UC-05 用户与班级：用户列表、创建（多角色去重）与停用保护。 */
class UserServiceTest {

    private UserMapper userMapper;
    private UserService service;

    @BeforeEach
    void setUp() {
        userMapper = mock(UserMapper.class);
        service = new UserService(userMapper);
    }

    private User user(long id, String loginName, String status) {
        User user = new User();
        user.setUserId(id);
        user.setLoginName(loginName);
        user.setDisplayName("用户" + id);
        user.setUserType("N");
        user.setStatus(status);
        return user;
    }

    private UserRoleRow roleRow(long userId, String role) {
        UserRoleRow row = new UserRoleRow();
        row.setUserId(userId);
        row.setRoleCode(role);
        return row;
    }

    @Test
    void listNormalizesPagingAndAggregatesRoles() {
        when(userMapper.list(null, null, "张", 0, 100)).thenReturn(List.of(user(1L, "u1", "ACTIVE"), user(2L, "u2", "ACTIVE")));
        when(userMapper.count(null, null, "张")).thenReturn(2L);
        when(userMapper.listRolesByUserIds(List.of(1L, 2L)))
                .thenReturn(List.of(roleRow(1L, "ADMIN"), roleRow(1L, "ANNOTATOR"), roleRow(2L, "STUDENT")));

        PageVO<UserVO> page = service.list(" ", null, " 张 ", 0, 500);

        assertEquals(2, page.items().size());
        assertEquals(2L, page.total());
        assertEquals(1, page.page());
        assertEquals(100, page.size());
        assertEquals(List.of("ADMIN", "ANNOTATOR"), page.items().get(0).roles());
        assertEquals(List.of("STUDENT"), page.items().get(1).roles());
    }

    @Test
    void listRejectsUnknownRoleCode() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.list("ROOT", null, null, 1, 20));
        assertEquals(ErrorCode.ROLE_INVALID, ex.getErrorCode());
        verifyNoInteractions(userMapper);
    }

    @Test
    void listSkipsRoleQueryWhenNoUsers() {
        when(userMapper.list(null, null, null, 0, 20)).thenReturn(List.of());
        when(userMapper.count(null, null, null)).thenReturn(0L);

        PageVO<UserVO> page = service.list(null, null, null, null, null);

        assertTrue(page.items().isEmpty());
        verify(userMapper, never()).listRolesByUserIds(anyList());
    }

    @Test
    void createRejectsDuplicateLoginName() {
        when(userMapper.countByLoginName("admin")).thenReturn(1L);
        UserRequests.Create req = new UserRequests.Create(" admin ", "管理员", "A", List.of("ADMIN"), "password1");

        BusinessException ex = assertThrows(BusinessException.class, () -> service.create(req));
        assertEquals(ErrorCode.DUPLICATE_LOGIN_NAME, ex.getErrorCode());
        verify(userMapper, never()).insert(any());
    }

    @Test
    void createRejectsInvalidRoleBeforeInserting() {
        when(userMapper.countByLoginName("newbie")).thenReturn(0L);
        UserRequests.Create req = new UserRequests.Create("newbie", "新人", "N", List.of("ADMIN", "ROOT"), "password1");

        BusinessException ex = assertThrows(BusinessException.class, () -> service.create(req));
        assertEquals(ErrorCode.ROLE_INVALID, ex.getErrorCode());
        verify(userMapper, never()).insert(any());
        verify(userMapper, never()).batchInsertRoles(anyLong(), anyList(), any());
    }

    @Test
    void createRejectsBlankRoleList() {
        when(userMapper.countByLoginName("newbie")).thenReturn(0L);
        UserRequests.Create req = new UserRequests.Create("newbie", "新人", "N", List.of("  "), "password1");

        BusinessException ex = assertThrows(BusinessException.class, () -> service.create(req));
        assertEquals(ErrorCode.ROLE_INVALID, ex.getErrorCode());
        verify(userMapper, never()).insert(any());
    }

    @Test
    void createTrimsDedupesRolesAndReloads() {
        when(userMapper.countByLoginName("newbie")).thenReturn(0L);
        AtomicReference<User> saved = new AtomicReference<>();
        doAnswer(inv -> {
            User u = inv.getArgument(0);
            u.setUserId(7L);
            saved.set(u);
            return 1;
        }).when(userMapper).insert(any(User.class));
        when(userMapper.findById(7L)).thenAnswer(inv -> saved.get());
        when(userMapper.listRolesByUserId(7L)).thenReturn(List.of(roleRow(7L, "ADMIN"), roleRow(7L, "ANNOTATOR")));

        UserVO vo = service.create(new UserRequests.Create(
                " newbie ", " 新人 ", "N", List.of("ADMIN", " ANNOTATOR ", "ADMIN"), "password1"));

        assertEquals(7L, vo.userId());
        assertEquals("newbie", vo.loginName());
        assertEquals("新人", vo.displayName());
        assertEquals("ACTIVE", vo.status());
        assertEquals(List.of("ADMIN", "ANNOTATOR"), vo.roles());
        verify(userMapper).batchInsertRoles(eq(7L), eq(List.of("ADMIN", "ANNOTATOR")), isNull());
    }

    @Test
    void createMapsDuplicateKeyToDuplicateLoginName() {
        when(userMapper.countByLoginName("newbie")).thenReturn(0L);
        doAnswer(inv -> {
            throw new DuplicateKeyException("dup");
        }).when(userMapper).insert(any(User.class));
        UserRequests.Create req = new UserRequests.Create("newbie", "新人", "N", List.of("STUDENT"), "password1");

        BusinessException ex = assertThrows(BusinessException.class, () -> service.create(req));
        assertEquals(ErrorCode.DUPLICATE_LOGIN_NAME, ex.getErrorCode());
        verify(userMapper, never()).batchInsertRoles(anyLong(), anyList(), any());
    }

    @Test
    void updateStatusRejectsMissingUser() {
        when(userMapper.findById(99L)).thenReturn(null);
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.updateStatus(99L, new UserRequests.Status("DISABLED", "离岗"), 1L));
        assertEquals(ErrorCode.USER_NOT_FOUND, ex.getErrorCode());
        verify(userMapper, never()).updateStatus(anyLong(), anyString());
    }

    @Test
    void updateStatusPreventsDisablingSelf() {
        when(userMapper.findById(1L)).thenReturn(user(1L, "admin", "ACTIVE"));
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.updateStatus(1L, new UserRequests.Status("DISABLED", null), 1L));
        assertEquals(ErrorCode.FORBIDDEN, ex.getErrorCode());
        verify(userMapper, never()).updateStatus(anyLong(), anyString());
    }

    @Test
    void updateStatusPersistsAndReloads() {
        User active = user(2L, "annotator", "ACTIVE");
        User disabled = user(2L, "annotator", "DISABLED");
        when(userMapper.findById(2L)).thenReturn(active, disabled);
        when(userMapper.listRolesByUserId(2L)).thenReturn(List.of(roleRow(2L, "ANNOTATOR")));

        UserVO vo = service.updateStatus(2L, new UserRequests.Status("DISABLED", "毕业"), 1L);

        assertEquals("DISABLED", vo.status());
        assertEquals(List.of("ANNOTATOR"), vo.roles());
        verify(userMapper).updateStatus(2L, "DISABLED");
    }

    @Test
    void getByIdRejectsMissingUser() {
        when(userMapper.findById(404L)).thenReturn(null);
        BusinessException ex = assertThrows(BusinessException.class, () -> service.getById(404L));
        assertEquals(ErrorCode.USER_NOT_FOUND, ex.getErrorCode());
    }
}