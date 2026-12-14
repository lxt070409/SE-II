package com.xilitai.teach;

import com.xilitai.common.security.AuthUserContext;
import com.xilitai.common.security.SecurityService;
import com.xilitai.common.web.ApiResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 班级学情接口（D 域，UC-23 查看班级学情）。
 */
@RestController
@RequestMapping("/teach/classes")
public class StatController {

    private final StatService statService;
    private final SecurityService securityService;

    public StatController(StatService statService, SecurityService securityService) {
        this.statService = statService;
        this.securityService = securityService;
    }

    /** 班级学情统计（operationId: teach.classStats）。 */
    @GetMapping("/{classId}/stats")
    public ApiResponse<StatVO.ClassStats> stats(
            AuthUserContext context,
            @PathVariable long classId,
            @RequestParam long exerciseId) {
        securityService.requireRole(context, "TEACHER");
        return ApiResponse.ok(statService.getClassStats(classId, exerciseId, context.userId()));
    }
}
