package com.xilitai.teach;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.OffsetDateTime;

/**
 * 跟进练习请求对象（D 域，UC-23）。
 */
public final class FollowupRequest {

    private FollowupRequest() {
    }

    /**
     * 发起跟进练习：以某个薄弱点为据，从教师已固化样例中选定一个版本，
     * 生成派生练习草稿（source_exercise_id 指向原练习）。
     *
     * <p>openAt/closeAt 缺省时继承原练习的时间窗；maxAttempts/feedbackPolicy 缺省
     * 继承原练习，教师后续可再调整后手动发布（不自动发布）。</p>
     */
    public record Create(
            @NotNull(message = "原练习不能为空") Long sourceExerciseId,
            @NotBlank(message = "薄弱点类型不能为空") String weakPointType,
            @NotBlank(message = "薄弱点代码不能为空") String weakPointCode,
            @NotNull(message = "样例版本不能为空") Long sampleVersionId,
            @NotBlank(message = "练习标题不能为空") @Size(max = 128) String title,
            @Size(max = 256) String targetScope,
            OffsetDateTime openAt,
            OffsetDateTime closeAt,
            Integer maxAttempts,
            String feedbackPolicy) {
    }
}
