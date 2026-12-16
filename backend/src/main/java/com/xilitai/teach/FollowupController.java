package com.xilitai.teach;

import com.xilitai.common.security.AuthUserContext;
import com.xilitai.common.security.SecurityService;
import com.xilitai.common.web.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 跟进练习接口（D 域，UC-23 跟进练习）。
 *
 * <p>教师依据学情薄弱点筛选已固化样例，发起派生练习草稿（不自动发布）。</p>
 */
@RestController
@RequestMapping("/teach/followup")
public class FollowupController {

    private final FollowupService followupService;
    private final SecurityService securityService;

    public FollowupController(FollowupService followupService, SecurityService securityService) {
        this.followupService = followupService;
        this.securityService = securityService;
    }

    /** 候选样例列表（operationId: teach.listFollowupCandidates）。 */
    @GetMapping("/candidates")
    public ApiResponse<FollowupVO.CandidateList> candidates(
            AuthUserContext context,
            @RequestParam String weakPointType,
            @RequestParam String weakPointCode) {
        securityService.requireRole(context, "TEACHER");
        return ApiResponse.ok(followupService.listCandidates(
                context.userId(), weakPointType, weakPointCode));
    }

    /** 发起跟进练习（operationId: teach.createFollowup）。 */
    @PostMapping
    public ApiResponse<FollowupVO.FollowupResult> create(
            AuthUserContext context,
            @Valid @RequestBody FollowupRequest.Create request) {
        securityService.requireRole(context, "TEACHER");
        return ApiResponse.ok(followupService.create(context.userId(), request));
    }
}
