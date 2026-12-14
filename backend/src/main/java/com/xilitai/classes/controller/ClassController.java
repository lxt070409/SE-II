package com.xilitai.classes.controller;

import com.xilitai.classes.dto.ClassRequests;
import com.xilitai.classes.service.ClassService;
import com.xilitai.classes.vo.ClassMemberVO;
import com.xilitai.classes.vo.ClassVO;
import com.xilitai.common.web.ApiResponse;
import com.xilitai.common.web.AuthContext;
import com.xilitai.common.web.BusinessException;
import com.xilitai.common.web.ErrorCode;
import com.xilitai.common.web.PageVO;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/classes")
public class ClassController {

    private final ClassService classService;

    public ClassController(ClassService classService) {
        this.classService = classService;
    }

    @GetMapping
    public ApiResponse<PageVO<ClassVO>> list(@RequestParam(required = false) Long teacherId,
                                             @RequestParam(required = false) String keyword,
                                             @RequestParam(defaultValue = "1") Integer page,
                                             @RequestParam(defaultValue = "20") Integer size,
                                             HttpServletRequest http) {
        requireAdmin(http);
        return ApiResponse.ok(classService.list(teacherId, keyword, page, size));
    }

    @PostMapping
    public ApiResponse<ClassVO> create(@Valid @RequestBody ClassRequests.Create req, HttpServletRequest http) {
        requireAdmin(http);
        return ApiResponse.ok(classService.create(req));
    }

    @GetMapping("/{classId}/members")
    public ApiResponse<PageVO<ClassMemberVO>> listMembers(@PathVariable Long classId,
                                                          @RequestParam(defaultValue = "false") Boolean includeLeft,
                                                          @RequestParam(defaultValue = "1") Integer page,
                                                          @RequestParam(defaultValue = "20") Integer size,
                                                          HttpServletRequest http) {
        requireAdmin(http);
        return ApiResponse.ok(classService.listMembers(classId, Boolean.TRUE.equals(includeLeft), page, size));
    }

    @PostMapping("/{classId}/members")
    public ApiResponse<PageVO<ClassMemberVO>> addMembers(@PathVariable Long classId,
                                                         @Valid @RequestBody ClassRequests.MemberAdd req,
                                                         HttpServletRequest http) {
        requireAdmin(http);
        return ApiResponse.ok(classService.addMembers(classId, req));
    }

    @PatchMapping("/{classId}/members/{studentId}")
    public ApiResponse<ClassMemberVO> updateMemberStatus(@PathVariable Long classId,
                                                         @PathVariable Long studentId,
                                                         @Valid @RequestBody ClassRequests.MemberStatus req,
                                                         HttpServletRequest http) {
        requireAdmin(http);
        return ApiResponse.ok(classService.updateMemberStatus(classId, studentId, req));
    }

    private static Long requireAdmin(HttpServletRequest request) {
        Long userId = AuthContext.requireUserId(request);
        if (!AuthContext.roles(request).contains("ADMIN")) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        return userId;
    }
}