package com.xilitai.classes.controller;

import com.xilitai.classes.dto.ClassRequests;
import com.xilitai.classes.service.ClassService;
import com.xilitai.classes.vo.ClassMemberVO;
import com.xilitai.classes.vo.ClassVO;
import com.xilitai.common.security.AuthUserContext;
import com.xilitai.common.security.SecurityService;
import com.xilitai.common.web.ApiResponse;
import com.xilitai.common.web.PageVO;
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

    private static final String ROLE_ADMIN = "ADMIN";

    private final ClassService classService;
    private final SecurityService securityService;

    public ClassController(ClassService classService, SecurityService securityService) {
        this.classService = classService;
        this.securityService = securityService;
    }

    @GetMapping
    public ApiResponse<PageVO<ClassVO>> list(@RequestParam(required = false) Long teacherId,
                                             @RequestParam(required = false) String keyword,
                                             @RequestParam(defaultValue = "1") Integer page,
                                             @RequestParam(defaultValue = "20") Integer size,
                                             AuthUserContext context) {
        requireAdmin(context);
        return ApiResponse.ok(classService.list(teacherId, keyword, page, size));
    }

    @PostMapping
    public ApiResponse<ClassVO> create(@Valid @RequestBody ClassRequests.Create req, AuthUserContext context) {
        requireAdmin(context);
        return ApiResponse.ok(classService.create(req));
    }

    @GetMapping("/{classId}/members")
    public ApiResponse<PageVO<ClassMemberVO>> listMembers(@PathVariable Long classId,
                                                          @RequestParam(defaultValue = "false") Boolean includeLeft,
                                                          @RequestParam(defaultValue = "1") Integer page,
                                                          @RequestParam(defaultValue = "20") Integer size,
                                                          AuthUserContext context) {
        requireAdmin(context);
        return ApiResponse.ok(classService.listMembers(classId, Boolean.TRUE.equals(includeLeft), page, size));
    }

    @PostMapping("/{classId}/members")
    public ApiResponse<PageVO<ClassMemberVO>> addMembers(@PathVariable Long classId,
                                                         @Valid @RequestBody ClassRequests.MemberAdd req,
                                                         AuthUserContext context) {
        requireAdmin(context);
        return ApiResponse.ok(classService.addMembers(classId, req));
    }

    @PatchMapping("/{classId}/members/{studentId}")
    public ApiResponse<ClassMemberVO> updateMemberStatus(@PathVariable Long classId,
                                                         @PathVariable Long studentId,
                                                         @Valid @RequestBody ClassRequests.MemberStatus req,
                                                         AuthUserContext context) {
        requireAdmin(context);
        return ApiResponse.ok(classService.updateMemberStatus(classId, studentId, req));
    }

    /** 管理端断言：一律走 D 域权限集中点，按本次会话的激活角色判定（设计 8.1）。 */
    private Long requireAdmin(AuthUserContext context) {
        securityService.requireRole(context, ROLE_ADMIN);
        return context.userId();
    }
}