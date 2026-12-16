package com.xilitai.teach;

import java.util.List;

/**
 * 跟进练习视图对象（D 域，UC-23）。
 */
public final class FollowupVO {

    private FollowupVO() {
    }

    /** 候选样例（覆盖指定薄弱点的已固化样例）。 */
    public record CandidateSample(
            long sampleId,
            long sampleVersionId,
            String title,
            String guideVersion,
            long coverCount) {
    }

    /** 候选样例分页结果。 */
    public record CandidateList(
            List<CandidateSample> items,
            long total) {
    }

    /** 发起跟进练习的结果。 */
    public record FollowupResult(
            long followupId,
            long sourceExerciseId,
            long newExerciseId,
            String weakPointType,
            String weakPointCode) {
    }
}
