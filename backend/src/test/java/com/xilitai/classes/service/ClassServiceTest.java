package com.xilitai.classes.service;

import com.xilitai.classes.dto.ClassRequests;
import com.xilitai.classes.mapper.ClassMapper;
import com.xilitai.classes.model.ClassInfo;
import com.xilitai.classes.model.ClassMember;
import com.xilitai.classes.vo.ClassMemberVO;
import com.xilitai.classes.vo.ClassVO;
import com.xilitai.common.web.BusinessException;
import com.xilitai.common.web.ErrorCode;
import com.xilitai.common.web.PageVO;
import com.xilitai.user.mapper.UserMapper;
import com.xilitai.user.model.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** UC-05 班级与成员：教师前置校验、成员角色校验、去重与退出状态。 */
class ClassServiceTest {

    private ClassMapper classMapper;
    private UserMapper userMapper;
    private ClassService service;

    @BeforeEach
    void setUp() {
        classMapper = mock(ClassMapper.class);
        userMapper = mock(UserMapper.class);
        service = new ClassService(classMapper, userMapper);
    }

    private User user(long id, String status) {
        User user = new User();
        user.setUserId(id);
        user.setDisplayName("用户" + id);
        user.setStatus(status);
        return user;
    }

    private ClassInfo classInfo(long id) {
        ClassInfo info = new ClassInfo();
        info.setClassId(id);
        info.setClassName("班级");
        info.setTeacherId(4L);
        return info;
    }

    private ClassMember member(long id, long classId, long studentId, String status) {
        ClassMember m = new ClassMember();
        m.setMemberId(id);
        m.setClassId(classId);
        m.setStudentId(studentId);
        m.setDisplayName("学生" + studentId);
        m.setStatus(status);
        return m;
    }

    @Test
    void listNormalizesPagingAndTrimsKeyword() {
        when(classMapper.list(4L, "法学", 0, 100)).thenReturn(List.of(classInfo(1L)));
        when(classMapper.count(4L, "法学")).thenReturn(1L);

        PageVO<ClassVO> page = service.list(4L, " 法学 ", 0, 500);

        assertEquals(1, page.items().size());
        assertEquals(1, page.page());
        assertEquals(100, page.size());
        assertEquals(1L, page.total());
    }

    @Test
    void createRejectsMissingTeacher() {
        when(userMapper.findById(9L)).thenReturn(null);
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.create(new ClassRequests.Create("班级", 9L, null, null)));
        assertEquals(ErrorCode.CLASS_TEACHER_INVALID, ex.getErrorCode());
        verifyNoInteractions(classMapper);
    }

    @Test
    void createRejectsInactiveTeacher() {
        when(userMapper.findById(4L)).thenReturn(user(4L, "DISABLED"));
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.create(new ClassRequests.Create("班级", 4L, null, null)));
        assertEquals(ErrorCode.CLASS_TEACHER_INVALID, ex.getErrorCode());
        verifyNoInteractions(classMapper);
    }

    @Test
    void createRejectsUserWithoutTeacherRole() {
        when(userMapper.findById(4L)).thenReturn(user(4L, "ACTIVE"));
        when(userMapper.countActiveRole(4L, "TEACHER")).thenReturn(0L);
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.create(new ClassRequests.Create("班级", 4L, null, null)));
        assertEquals(ErrorCode.CLASS_TEACHER_INVALID, ex.getErrorCode());
        verifyNoInteractions(classMapper);
    }

    @Test
    void createTrimsFieldsAndReturnsSavedClass() {
        when(userMapper.findById(4L)).thenReturn(user(4L, "ACTIVE"));
        when(userMapper.countActiveRole(4L, "TEACHER")).thenReturn(1L);
        AtomicReference<ClassInfo> saved = new AtomicReference<>();
        doAnswer(inv -> {
            ClassInfo info = inv.getArgument(0);
            info.setClassId(9L);
            saved.set(info);
            return 1;
        }).when(classMapper).insert(any(ClassInfo.class));
        when(classMapper.findById(9L)).thenAnswer(inv -> saved.get());

        ClassVO vo = service.create(new ClassRequests.Create(" 法学 1 班 ", 4L, "  ", " 备注 "));

        assertEquals(9L, vo.classId());
        assertEquals("法学 1 班", vo.className());
        assertNull(vo.term());
        assertEquals("备注", vo.description());
        assertEquals(4L, vo.teacherId());
    }

    @Test
    void createRejectsWhenClassCannotBeReloaded() {
        when(userMapper.findById(4L)).thenReturn(user(4L, "ACTIVE"));
        when(userMapper.countActiveRole(4L, "TEACHER")).thenReturn(1L);
        doAnswer(inv -> {
            ((ClassInfo) inv.getArgument(0)).setClassId(9L);
            return 1;
        }).when(classMapper).insert(any(ClassInfo.class));
        when(classMapper.findById(9L)).thenReturn(null);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.create(new ClassRequests.Create("班级", 4L, null, null)));
        assertEquals(ErrorCode.CLASS_NOT_FOUND, ex.getErrorCode());
    }

    @Test
    void listMembersRejectsMissingClass() {
        when(classMapper.findById(9L)).thenReturn(null);
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.listMembers(9L, false, 1, 20));
        assertEquals(ErrorCode.CLASS_NOT_FOUND, ex.getErrorCode());
        verify(classMapper, never()).listMembers(anyLong(), eq(false), anyInt(), anyInt());
    }

    @Test
    void listMembersMapsPagingAndPassesIncludeLeft() {
        when(classMapper.findById(1L)).thenReturn(classInfo(1L));
        when(classMapper.listMembers(1L, true, 20, 20)).thenReturn(List.of(member(1L, 1L, 5L, "LEFT")));
        when(classMapper.countMembers(1L, true)).thenReturn(1L);

        PageVO<ClassMemberVO> page = service.listMembers(1L, true, 2, 20);

        assertEquals(1, page.items().size());
        assertEquals("LEFT", page.items().get(0).status());
        assertEquals(2, page.page());
    }

    private static int anyInt() {
        return org.mockito.ArgumentMatchers.anyInt();
    }

    @Test
    void addMembersRejectsUnknownOrNonStudentMember() {
        when(classMapper.findById(1L)).thenReturn(classInfo(1L));
        when(userMapper.findById(5L)).thenReturn(user(5L, "ACTIVE"));
        when(userMapper.countActiveRole(5L, "STUDENT")).thenReturn(0L);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.addMembers(1L, new ClassRequests.MemberAdd(List.of(5L))));
        assertEquals(ErrorCode.CLASS_MEMBER_ROLE_INVALID, ex.getErrorCode());
        verify(classMapper, never()).upsertMember(anyLong(), anyLong());
    }

    @Test
    void addMembersRejectsNullStudentId() {
        when(classMapper.findById(1L)).thenReturn(classInfo(1L));
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.addMembers(1L, new ClassRequests.MemberAdd(java.util.Arrays.asList(5L, (Long) null))));
        assertEquals(ErrorCode.CLASS_MEMBER_ROLE_INVALID, ex.getErrorCode());
    }

    @Test
    void addMembersDedupesUpsertsAndReturnsCurrentMembers() {
        when(classMapper.findById(1L)).thenReturn(classInfo(1L));
        when(userMapper.findById(5L)).thenReturn(user(5L, "ACTIVE"));
        when(userMapper.countActiveRole(5L, "STUDENT")).thenReturn(1L);
        when(userMapper.findById(6L)).thenReturn(user(6L, "ACTIVE"));
        when(userMapper.countActiveRole(6L, "STUDENT")).thenReturn(1L);
        when(classMapper.countMembers(1L, false)).thenReturn(2L);
        when(classMapper.listMembers(1L, false, 0, 2))
                .thenReturn(List.of(member(1L, 1L, 5L, "ACTIVE"), member(2L, 1L, 6L, "ACTIVE")));

        PageVO<ClassMemberVO> page = service.addMembers(1L,
                new ClassRequests.MemberAdd(List.of(5L, 6L, 5L)));

        assertEquals(2, page.items().size());
        assertEquals(2, page.size());
        verify(classMapper, times(2)).upsertMember(anyLong(), anyLong());
    }

    @Test
    void addMembersQueriesAtLeastOneRowWhenClassEmpty() {
        when(classMapper.findById(1L)).thenReturn(classInfo(1L));
        when(classMapper.countMembers(1L, false)).thenReturn(0L);
        when(classMapper.listMembers(1L, false, 0, 1)).thenReturn(List.of());

        PageVO<ClassMemberVO> page = service.addMembers(1L, new ClassRequests.MemberAdd(List.of()));

        assertTrue(page.items().isEmpty());
        assertEquals(1, page.size());
    }

    @Test
    void updateMemberStatusRejectsMissingMember() {
        when(classMapper.findById(1L)).thenReturn(classInfo(1L));
        when(classMapper.findMember(1L, 5L)).thenReturn(null);
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.updateMemberStatus(1L, 5L, new ClassRequests.MemberStatus("LEFT")));
        assertEquals(ErrorCode.CLASS_MEMBER_NOT_FOUND, ex.getErrorCode());
        verify(classMapper, never()).updateMemberStatus(anyLong(), anyLong(), anyString());
    }

    @Test
    void updateMemberStatusPersistsAndReturnsLeftMember() {
        when(classMapper.findById(1L)).thenReturn(classInfo(1L));
        when(classMapper.findMember(1L, 5L)).thenReturn(member(1L, 1L, 5L, "ACTIVE"), member(1L, 1L, 5L, "LEFT"));

        ClassMemberVO vo = service.updateMemberStatus(1L, 5L, new ClassRequests.MemberStatus("LEFT"));

        assertEquals("LEFT", vo.status());
        verify(classMapper).updateMemberStatus(1L, 5L, "LEFT");
    }

    @Test
    void updateMemberStatusRejectsMemberDisappearingAfterUpdate() {
        when(classMapper.findById(1L)).thenReturn(classInfo(1L));
        when(classMapper.findMember(1L, 5L)).thenReturn(member(1L, 1L, 5L, "ACTIVE"), (ClassMember) null);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.updateMemberStatus(1L, 5L, new ClassRequests.MemberStatus("LEFT")));
        assertEquals(ErrorCode.CLASS_MEMBER_NOT_FOUND, ex.getErrorCode());
    }
}