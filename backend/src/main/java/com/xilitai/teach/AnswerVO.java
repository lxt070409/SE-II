package com.xilitai.teach;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 作答与比对视图对象（D 域，UC-21 / UC-22）。
 */
public final class AnswerVO {

    private AnswerVO() {
    }

    /** 提交结果。 */
    public record SubmitResult(
            long answerId,
            int attemptNo,
            String status) {
    }

    /** 作答摘要。 */
    public record AnswerSummary(
            long answerId,
            int attemptNo,
            String status,
            String completeness,
            OffsetDateTime submittedAt,
            int viewCount) {
    }

    /**
     * 比对结果视图。propCounts 为五类命题结论条数，relCounts 为四类关系差异条数，
     * items 为逐条结论。
     */
    public record ComparisonDetail(
            long comparisonId,
            long answerId,
            long sampleVersionId,
            List<CountEntry> propCounts,
            List<CountEntry> relCounts,
            List<ComparisonItemVO> items,
            OffsetDateTime computedAt) {
    }

    /** 结论条数条目。 */
    public record CountEntry(
            String code,
            int count) {
    }

    /** 比对条目视图。explanation 为对应标准答案条目的教师解释说明（F 策略返回）。 */
    public record ComparisonItemVO(
            String itemType,
            String answerRef,
            String keyRef,
            String conclusion,
            String explanationRef,
            String explanation) {
    }
}
