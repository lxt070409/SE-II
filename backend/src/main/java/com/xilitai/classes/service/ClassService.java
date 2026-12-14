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
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

@Service
public class ClassService {

    private final ClassMapper classMapper;
    private final UserMapper userMapper;

    public ClassService(ClassMapper classMapper, UserMapper userMapper) {
        this.classMapper = classMapper;
        this.userMapper = userMapper;
    }

    public PageVO<ClassVO> list(Long teacherId, String keyword, Integer page, Integer size) {
        int p = normalizePage(page);
        int s = normalizeSize(size);
        String kw = blankToNull(keyword);
        List<ClassVO> items = classMapper.list(teacherId, kw, (p - 1) * s, s).stream()
                .map(ClassVO::from).toList();
        long total = classMapper.count(teacherId, kw);
        return new PageVO<>(items, total, p, s);
    }

    public ClassVO create(ClassRequests.Create req) {
        User teacher = userMapper.findById(req.teacherId());
        if (teacher == null || !"ACTIVE".equals(teacher.getStatus())
                || userMapper.countActiveRole(teacher.getUserId(), "TEACHER") == 0) {
            throw new BusinessException(ErrorCode.CLASS_TEACHER_INVALID);
        }
        ClassInfo info = new ClassInfo();
        info.setClassName(req.className().trim());
        info.setTeacherId(req.teacherId());
        info.setTerm(blankToNull(req.term()));
        info.setDescription(blankToNull(req.description()));
        classMapper.insert(info);
        ClassInfo saved = classMapper.findById(info.getClassId());
        if (saved == null) {
            throw new BusinessException(ErrorCode.CLASS_NOT_FOUND);
        }
        return ClassVO.from(saved);
    }

    public PageVO<ClassMemberVO> listMembers(Long classId, boolean includeLeft, Integer page, Integer size) {
        requireClass(classId);
        int p = normalizePage(page);
        int s = normalizeSize(size);
        List<ClassMemberVO> items = classMapper.listMembers(classId, includeLeft, (p - 1) * s, s).stream()
                .map(ClassMemberVO::from).toList();
        long total = classMapper.countMembers(classId, includeLeft);
        return new PageVO<>(items, total, p, s);
    }

    @Transactional(rollbackFor = Exception.class)
    public PageVO<ClassMemberVO> addMembers(Long classId, ClassRequests.MemberAdd req) {
        requireClass(classId);
        Set<Long> studentIds = new LinkedHashSet<>(req.studentIds());
        for (Long studentId : studentIds) {
            if (studentId == null) {
                throw new BusinessException(ErrorCode.CLASS_MEMBER_ROLE_INVALID);
            }
            User user = userMapper.findById(studentId);
            if (user == null || !"ACTIVE".equals(user.getStatus())
                    || userMapper.countActiveRole(studentId, "STUDENT") == 0) {
                throw new BusinessException(ErrorCode.CLASS_MEMBER_ROLE_INVALID);
            }
        }
        for (Long studentId : studentIds) {
            classMapper.upsertMember(classId, studentId);
        }
        long total = classMapper.countMembers(classId, false);
        int s = (int) Math.max(total, 1);
        List<ClassMemberVO> items = classMapper.listMembers(classId, false, 0, s).stream()
                .map(ClassMemberVO::from).toList();
        return new PageVO<>(items, total, 1, s);
    }

    public ClassMemberVO updateMemberStatus(Long classId, Long studentId, ClassRequests.MemberStatus req) {
        requireClass(classId);
        ClassMember member = classMapper.findMember(classId, studentId);
        if (member == null) {
            throw new BusinessException(ErrorCode.CLASS_MEMBER_NOT_FOUND);
        }
        classMapper.updateMemberStatus(classId, studentId, req.status());
        ClassMember updated = classMapper.findMember(classId, studentId);
        if (updated == null) {
            throw new BusinessException(ErrorCode.CLASS_MEMBER_NOT_FOUND);
        }
        return ClassMemberVO.from(updated);
    }

    private void requireClass(Long classId) {
        if (classMapper.findById(classId) == null) {
            throw new BusinessException(ErrorCode.CLASS_NOT_FOUND);
        }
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
