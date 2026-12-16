package com.xilitai.teach;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 跟进练习数据访问（D 域，UC-23）。
 *
 * <p>跨聚合：tch_followup；派生练习复用 tch_exercise（{@link ExerciseMapper}）。</p>
 */
@Mapper
public interface FollowupMapper {

    /** 按薄弱点类型与代码，筛选教师本人已固化样例中覆盖该薄弱点的版本。 */
    List<CandidateRow> listCandidateSamples(@Param("teacherId") long teacherId,
                                            @Param("weakPointType") String weakPointType,
                                            @Param("weakPointCode") String weakPointCode,
                                            @Param("l1") String l1,
                                            @Param("l2") String l2);

    /** 统计某样例版本是否覆盖指定薄弱点（用于候选去重/校验）。 */
    long countCandidateItems(@Param("sampleVersionId") long sampleVersionId,
                             @Param("weakPointType") String weakPointType,
                             @Param("weakPointCode") String weakPointCode,
                             @Param("l1") String l1,
                             @Param("l2") String l2);

    /** 写入跟进练习记录。 */
    int insertFollowup(FollowupEntity followup);

    /** 按 ID 取跟进练习记录。 */
    FollowupRow findFollowup(@Param("followupId") long followupId);

    // ---- 行映射 ----

    record CandidateRow(
            long sampleId,
            long sampleVersionId,
            String title,
            String guideVersion,
            long coverCount) {
    }

    record FollowupRow(
            long followupId,
            long sourceExerciseId,
            long newExerciseId,
            String weakPointType,
            String weakPointCode,
            String targetScope) {
    }

    // ---- 插入实体 ----

    class FollowupEntity {
        private long followupId;
        private long sourceExerciseId;
        private long newExerciseId;
        private String weakPointType;
        private String weakPointCode;
        private String targetScope;
        private Long createdBy;

        public long getFollowupId() { return followupId; }
        public void setFollowupId(long followupId) { this.followupId = followupId; }
        public long getSourceExerciseId() { return sourceExerciseId; }
        public void setSourceExerciseId(long sourceExerciseId) { this.sourceExerciseId = sourceExerciseId; }
        public long getNewExerciseId() { return newExerciseId; }
        public void setNewExerciseId(long newExerciseId) { this.newExerciseId = newExerciseId; }
        public String getWeakPointType() { return weakPointType; }
        public void setWeakPointType(String weakPointType) { this.weakPointType = weakPointType; }
        public String getWeakPointCode() { return weakPointCode; }
        public void setWeakPointCode(String weakPointCode) { this.weakPointCode = weakPointCode; }
        public String getTargetScope() { return targetScope; }
        public void setTargetScope(String targetScope) { this.targetScope = targetScope; }
        public Long getCreatedBy() { return createdBy; }
        public void setCreatedBy(Long createdBy) { this.createdBy = createdBy; }
    }
}
