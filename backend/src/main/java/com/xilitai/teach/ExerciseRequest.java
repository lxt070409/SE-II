package com.xilitai.teach;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 练习请求对象（D 域，UC-20）。
 */
public final class ExerciseRequest {

    private ExerciseRequest() {
    }

    /** 发布练习请求。 */
    public record PublishExercise(
            @NotNull(message = "样例版本不能为空") Long sampleVersionId,
            @NotBlank(message = "练习标题不能为空") String title,
            @NotNull(message = "开放时间不能为空") OffsetDateTime openAt,
            @NotNull(message = "截止时间不能为空") OffsetDateTime closeAt,
            @Min(value = 1, message = "可重作次数至少为 1") Integer maxAttempts,
            String feedbackPolicy,
            @NotEmpty(message = "发布对象不能为空") List<@Valid Target> targets) {
    }

    /** 发布对象。 */
    public record Target(
            @NotBlank(message = "对象类型不能为空") String targetType,
            Long classId,
            Long studentId) {
    }
}
