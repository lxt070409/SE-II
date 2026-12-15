package com.xilitai.teach;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 练习视图对象（D 域，UC-20 / UC-21）。
 */
public final class ExerciseVO {

    private ExerciseVO() {
    }

    /** 练习摘要。 */
    public record ExerciseSummary(
            long exerciseId,
            String title,
            OffsetDateTime openAt,
            OffsetDateTime closeAt,
            int maxAttempts,
            String feedbackPolicy,
            String status) {
    }

    /** 练习详情（学生作答视角）。 */
    public record ExerciseDetail(
            long exerciseId,
            String title,
            String textSnapshot,
            String guideVersion,
            OffsetDateTime openAt,
            OffsetDateTime closeAt,
            int maxAttempts,
            String feedbackPolicy,
            String status,
            List<SampleVO.SampleItemVO> answerItems) {
    }

    /** 发布结果（逐对象，部分成功语义）。 */
    public record PublishResult(
            long exerciseId,
            List<TargetResult> succeeded,
            List<TargetResult> failed) {
    }

    /** 单个对象发布结果。失败项携带 failReason。 */
    public record TargetResult(
            long targetId,
            String targetType,
            Long classId,
            Long studentId,
            String failReason) {
    }
}
