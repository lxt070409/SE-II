package com.xilitai.teach;

import com.xilitai.common.security.AuthUserContext;
import com.xilitai.common.security.SecurityService;
import com.xilitai.common.web.ApiResponse;
import com.xilitai.common.web.PageVO;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 练习接口（D 域，UC-20 发布练习）。
 */
@RestController
@RequestMapping("/teach/exercises")
public class ExerciseController {

    private final ExerciseService exerciseService;
    private final SecurityService securityService;

    public ExerciseController(ExerciseService exerciseService, SecurityService securityService) {
        this.exerciseService = exerciseService;
        this.securityService = securityService;
    }

    /** 发布练习（operationId: teach.publishExercise）。 */
    @PostMapping
    public ApiResponse<ExerciseVO.PublishResult> publish(
            AuthUserContext context,
            @Valid @RequestBody ExerciseRequest.PublishExercise request) {
        securityService.requireRole(context, "TEACHER");
        return ApiResponse.ok(exerciseService.publishExercise(context.userId(), request));
    }

    /** 发布已有草稿（operationId: teach.publishDraft）。 */
    @PostMapping("/{exerciseId}/publish")
    public ApiResponse<ExerciseVO.PublishResult> publishDraft(
            AuthUserContext context,
            @PathVariable long exerciseId,
            @Valid @RequestBody ExerciseRequest.PublishDraft request) {
        securityService.requireRole(context, "TEACHER");
        return ApiResponse.ok(exerciseService.publishDraft(context.userId(), exerciseId, request));
    }

    /** 练习列表（operationId: teach.listExercises）：教师看本人发布，学生看本人可作答练习。 */
    @GetMapping
    public ApiResponse<PageVO<ExerciseVO.ExerciseSummary>> list(
            AuthUserContext context,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        securityService.requireAnyRole(context, "TEACHER", "STUDENT");
        boolean teacher = "TEACHER".equals(context.activeRole());
        var items = teacher
                ? exerciseService.listExercises(context.userId(), page, size)
                : exerciseService.listExercisesForStudent(context.userId(), page, size);
        long total = teacher
                ? exerciseService.countExercises(context.userId())
                : exerciseService.countExercisesForStudent(context.userId());
        return ApiResponse.ok(new PageVO<>(items, total, page, size));
    }

    /** 练习详情（operationId: teach.getExercise）。 */
    @GetMapping("/{exerciseId}")
    public ApiResponse<ExerciseVO.ExerciseDetail> detail(
            AuthUserContext context,
            @PathVariable long exerciseId) {
        securityService.requireAnyRole(context, "TEACHER", "STUDENT");
        return ApiResponse.ok(exerciseService.getExercise(
                exerciseId, context.userId(), context.activeRole()));
    }

    /** 撤回发布。 */
    @PostMapping("/{exerciseId}/withdraw")
    public ApiResponse<Void> withdraw(
            AuthUserContext context,
            @PathVariable long exerciseId) {
        securityService.requireRole(context, "TEACHER");
        exerciseService.withdraw(exerciseId, context.userId());
        return ApiResponse.ok();
    }
}
