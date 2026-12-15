package com.xilitai.teach;

import java.math.BigDecimal;
import java.util.List;

/**
 * 班级学情视图对象（D 域，UC-23）。
 */
public final class StatVO {

    private StatVO() {
    }

    /** 学情总览。 */
    public record ClassStats(
            long classId,
            long exerciseId,
            long expectedStudents,
            long submittedStudents,
            List<Long> unsubmittedStudentIds,
            BigDecimal averageCompleteness,
            boolean sampleInsufficient,
            List<ConclusionCount> conclusionCounts,
            List<WeakPoint> weakPoints) {
    }

    /** 结论分布条目。 */
    public record ConclusionCount(
            String conclusion,
            long count) {
    }

    /** 薄弱点条目（按一级标签 / 二级标签 / 关系类型维度，非 OK 占比降序）。 */
    public record WeakPoint(
            String dimension,
            String code,
            String labelL1,
            String labelL2,
            String relType,
            long totalCount,
            long errorCount,
            BigDecimal errorRate,
            List<TypicalError> typicalErrors) {
    }

    /** 典型错误（按结论代码频次降序）。 */
    public record TypicalError(
            String conclusion,
            long count) {
    }
}
