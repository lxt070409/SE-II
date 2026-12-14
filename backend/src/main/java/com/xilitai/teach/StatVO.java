package com.xilitai.teach;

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
            List<ConclusionCount> conclusionCounts,
            List<WeakPoint> weakPoints) {
    }

    /** 结论分布条目。 */
    public record ConclusionCount(
            String conclusion,
            long count) {
    }

    /** 薄弱点条目。 */
    public record WeakPoint(
            String labelL1,
            String labelL2,
            String relType,
            long errorCount) {
    }
}
