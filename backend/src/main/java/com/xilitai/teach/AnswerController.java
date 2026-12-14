package com.xilitai.teach;

import com.xilitai.common.security.AuthUserContext;
import com.xilitai.common.security.SecurityService;
import com.xilitai.common.web.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 作答与比对接口（D 域，UC-21 作答练习 / UC-22 查看比对结果）。
 */
@RestController
@RequestMapping("/teach/exercises/{exerciseId}")
public class AnswerController {

    private final AnswerService answerService;
    private final SecurityService securityService;

    public AnswerController(AnswerService answerService, SecurityService securityService) {
        this.answerService = answerService;
        this.securityService = securityService;
    }

    /** 保存作答草稿（operationId: teach.saveAnswer）。 */
    @PutMapping("/answers")
    public ApiResponse<Long> save(
            AuthUserContext context,
            @PathVariable long exerciseId,
            @Valid @RequestBody AnswerRequest.SubmitAnswer request) {
        securityService.requireRole(context, "STUDENT");
        long answerId = answerService.saveAnswer(context.userId(), exerciseId, request);
        return ApiResponse.ok(answerId);
    }

    /** 提交作答（operationId: teach.submitAnswer）。 */
    @PostMapping("/answers/submit")
    public ApiResponse<AnswerVO.SubmitResult> submit(
            AuthUserContext context,
            @PathVariable long exerciseId,
            @Valid @RequestBody AnswerRequest.SubmitAnswer request) {
        securityService.requireRole(context, "STUDENT");
        return ApiResponse.ok(answerService.submitAnswer(context.userId(), exerciseId, request));
    }

    /** 查看比对结果（operationId: teach.getComparison）。 */
    @GetMapping("/comparison")
    public ApiResponse<AnswerVO.ComparisonDetail> comparison(
            AuthUserContext context,
            @PathVariable long exerciseId) {
        securityService.requireRole(context, "STUDENT");
        return ApiResponse.ok(answerService.getComparison(context.userId(), exerciseId));
    }
}
