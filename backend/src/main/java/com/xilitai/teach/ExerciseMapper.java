package com.xilitai.teach;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 练习数据访问（D 域，UC-20）。
 *
 * <p>跨聚合：tch_exercise / tch_exercise_target。</p>
 */
@Mapper
public interface ExerciseMapper {

    // ---- 练习 ----

    /** 分页列出某教师创建的草稿与本人发布的练习。 */
    List<ExerciseRow> listExercises(@Param("teacherId") long teacherId,
                                    @Param("offset") int offset,
                                    @Param("size") int size);

    /** 统计某教师创建的草稿与本人发布的练习总数。 */
    long countExercises(@Param("teacherId") long teacherId);

    /** 分页列出面向某学生可作答的练习（已发布且 target 含本人）。 */
    List<ExerciseRow> listExercisesForStudent(@Param("studentId") long studentId,
                                              @Param("offset") int offset,
                                              @Param("size") int size);

    /** 统计面向某学生可作答的练习总数。 */
    long countExercisesForStudent(@Param("studentId") long studentId);

    /** 统计学生对练习的有效发布对象数（非失败 target，班级需当前在班）。 */
    long countAccessibleTargetsForStudent(@Param("exerciseId") long exerciseId,
                                          @Param("studentId") long studentId);

    /** 统计学生在教师任课班级中的有效成员关系数。 */
    long countActiveMembershipInTeacherClass(@Param("studentId") long studentId,
                                             @Param("teacherId") long teacherId);

    /** 统计学生在教师任课班级中的历史成员关系数（含已离班）。 */
    long countAnyMembershipInTeacherClass(@Param("studentId") long studentId,
                                          @Param("teacherId") long teacherId);

    /** 按 ID 取练习。 */
    ExerciseRow findExercise(@Param("exerciseId") long exerciseId);

    /** 新建练习。 */
    int insertExercise(ExerciseEntity exercise);

    /** 更新练习状态（发布/撤回/结束）。 */
    int updateExerciseStatus(@Param("exerciseId") long exerciseId,
                             @Param("status") String status);

    /** 标记发布时间与发布人。 */
    int markPublished(@Param("exerciseId") long exerciseId,
                      @Param("publishedBy") long publishedBy,
                      @Param("publishedAt") OffsetDateTime publishedAt);

    // ---- 对象 ----

    /** 列出练习的对象。 */
    List<TargetRow> listTargets(@Param("exerciseId") long exerciseId);

    /** 列出面向某学生的练习对象（待作答）。 */
    List<TargetRow> listTargetsByStudent(@Param("studentId") long studentId);

    /** 插入对象记录。 */
    int insertTarget(TargetEntity target);

    /** 更新对象状态。 */
    int updateTargetStatus(@Param("targetId") long targetId, @Param("status") String status);

    // ---- 行映射 ----

    record ExerciseRow(
            long exerciseId,
            long sampleVersionId,
            String title,
            OffsetDateTime openAt,
            OffsetDateTime closeAt,
            int maxAttempts,
            String feedbackPolicy,
            Long publishedBy,
            OffsetDateTime publishedAt,
            String status,
            Long sourceExerciseId,
            Long createdBy) {

        /** 兼容既有测试与调用方的 11 参构造（无 created_by）。 */
        public ExerciseRow(long exerciseId,
                           long sampleVersionId,
                           String title,
                           OffsetDateTime openAt,
                           OffsetDateTime closeAt,
                           int maxAttempts,
                           String feedbackPolicy,
                           Long publishedBy,
                           OffsetDateTime publishedAt,
                           String status,
                           Long sourceExerciseId) {
            this(exerciseId, sampleVersionId, title, openAt, closeAt, maxAttempts,
                    feedbackPolicy, publishedBy, publishedAt, status, sourceExerciseId, null);
        }
    }

    record TargetRow(
            long targetId,
            long exerciseId,
            String targetType,
            Long classId,
            Long studentId,
            String status,
            String failReason) {
    }

    // ---- 插入实体（可变，用于回填主键） ----

    class ExerciseEntity {
        private long exerciseId;
        private long sampleVersionId;
        private String title;
        private OffsetDateTime openAt;
        private OffsetDateTime closeAt;
        private int maxAttempts;
        private String feedbackPolicy;
        private Long publishedBy;
        private OffsetDateTime publishedAt;
        private String status;
        private Long sourceExerciseId;
        private Long createdBy;

        public long getExerciseId() { return exerciseId; }
        public void setExerciseId(long exerciseId) { this.exerciseId = exerciseId; }
        public long getSampleVersionId() { return sampleVersionId; }
        public void setSampleVersionId(long sampleVersionId) { this.sampleVersionId = sampleVersionId; }
        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title; }
        public OffsetDateTime getOpenAt() { return openAt; }
        public void setOpenAt(OffsetDateTime openAt) { this.openAt = openAt; }
        public OffsetDateTime getCloseAt() { return closeAt; }
        public void setCloseAt(OffsetDateTime closeAt) { this.closeAt = closeAt; }
        public int getMaxAttempts() { return maxAttempts; }
        public void setMaxAttempts(int maxAttempts) { this.maxAttempts = maxAttempts; }
        public String getFeedbackPolicy() { return feedbackPolicy; }
        public void setFeedbackPolicy(String feedbackPolicy) { this.feedbackPolicy = feedbackPolicy; }
        public Long getPublishedBy() { return publishedBy; }
        public void setPublishedBy(Long publishedBy) { this.publishedBy = publishedBy; }
        public OffsetDateTime getPublishedAt() { return publishedAt; }
        public void setPublishedAt(OffsetDateTime publishedAt) { this.publishedAt = publishedAt; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public Long getSourceExerciseId() { return sourceExerciseId; }
        public void setSourceExerciseId(Long sourceExerciseId) { this.sourceExerciseId = sourceExerciseId; }
        public Long getCreatedBy() { return createdBy; }
        public void setCreatedBy(Long createdBy) { this.createdBy = createdBy; }
    }

    class TargetEntity {
        private long targetId;
        private long exerciseId;
        private String targetType;
        private Long classId;
        private Long studentId;
        private String status;
        private String failReason;

        public long getTargetId() { return targetId; }
        public void setTargetId(long targetId) { this.targetId = targetId; }
        public long getExerciseId() { return exerciseId; }
        public void setExerciseId(long exerciseId) { this.exerciseId = exerciseId; }
        public String getTargetType() { return targetType; }
        public void setTargetType(String targetType) { this.targetType = targetType; }
        public Long getClassId() { return classId; }
        public void setClassId(Long classId) { this.classId = classId; }
        public Long getStudentId() { return studentId; }
        public void setStudentId(Long studentId) { this.studentId = studentId; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public String getFailReason() { return failReason; }
        public void setFailReason(String failReason) { this.failReason = failReason; }
    }
}
