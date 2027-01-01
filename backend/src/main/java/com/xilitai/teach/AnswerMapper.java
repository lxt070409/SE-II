package com.xilitai.teach;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * 作答与比对数据访问（D 域，UC-21 / UC-22）。
 *
 * <p>跨聚合：tch_answer / tch_answer_item / tch_comparison / tch_comparison_item。</p>
 */
@Mapper
public interface AnswerMapper {

    // ---- 作答 ----

    /** 取某学生某练习的最新作答（按轮次降序，不区分状态）。 */
    AnswerRow findLatestAnswer(@Param("exerciseId") long exerciseId,
                               @Param("studentId") long studentId);

    /** 取某学生某练习的最新已提交作答（按轮次降序，仅 SUBMITTED，用于查看比对结果）。 */
    AnswerRow findLatestSubmittedAnswer(@Param("exerciseId") long exerciseId,
                                        @Param("studentId") long studentId);

    /** 取某学生某练习的已提交作答数。 */
    long countSubmitted(@Param("exerciseId") long exerciseId,
                        @Param("studentId") long studentId);

    /** 按 ID 取作答。 */
    AnswerRow findAnswer(@Param("answerId") long answerId);

    /** 新建作答（一轮一行）。 */
    int insertAnswer(AnswerEntity answer);

    /** 提交作答（写状态、完成度、提交时间）。 */
    int submitAnswer(@Param("answerId") long answerId,
                     @Param("status") String status,
                     @Param("completeness") BigDecimal completeness,
                     @Param("submittedAt") OffsetDateTime submittedAt);

    /** 累加查看次数并记录最近查看时间。 */
    int recordView(@Param("answerId") long answerId,
                   @Param("viewedAt") OffsetDateTime viewedAt);

    // ---- 作答明细 ----

    /** 删除某作答轮次的全部明细（编辑草稿重写）。 */
    int deleteItemsByAnswer(@Param("answerId") long answerId);

    /** 插入作答明细。 */
    int insertAnswerItem(AnswerItemEntity item);

    /** 取作答轮次的全部明细。 */
    List<AnswerItemRow> listAnswerItems(@Param("answerId") long answerId);

    // ---- 比对 ----

    /** 取某作答轮次的比对结果。 */
    ComparisonRow findComparison(@Param("answerId") long answerId);

    /** 新建比对结果。 */
    int insertComparison(ComparisonEntity comparison);

    /** 取比对条目。 */
    List<ComparisonItemRow> listComparisonItems(@Param("comparisonId") long comparisonId);

    /** 插入比对条目。 */
    int insertComparisonItem(ComparisonItemEntity item);

    // ---- 行映射 ----

    record AnswerRow(
            long answerId,
            long exerciseId,
            long studentId,
            int attemptNo,
            String status,
            BigDecimal completeness,
            OffsetDateTime submittedAt,
            int viewCount,
            OffsetDateTime lastViewedAt) {
    }

    record AnswerItemRow(
            long answerItemId,
            long answerId,
            String itemType,
            int seqNo,
            Integer charStart,
            Integer charEnd,
            String labelL1,
            String labelL2,
            String relType,
            String fromSeq,
            String toSeq) {
    }

    record ComparisonRow(
            long comparisonId,
            long answerId,
            long sampleVersionId,
            String propCounts,
            String relCounts,
            OffsetDateTime computedAt) {
    }

    record ComparisonItemRow(
            long cmpItemId,
            long comparisonId,
            String itemType,
            String answerRef,
            String keyRef,
            String conclusion,
            String explanationRef) {
    }

    // ---- 插入实体（可变，用于回填主键） ----

    class AnswerEntity {
        private long answerId;
        private long exerciseId;
        private long studentId;
        private int attemptNo;
        private String status;
        private BigDecimal completeness;
        private OffsetDateTime submittedAt;
        private int viewCount;
        private OffsetDateTime lastViewedAt;

        public long getAnswerId() { return answerId; }
        public void setAnswerId(long answerId) { this.answerId = answerId; }
        public long getExerciseId() { return exerciseId; }
        public void setExerciseId(long exerciseId) { this.exerciseId = exerciseId; }
        public long getStudentId() { return studentId; }
        public void setStudentId(long studentId) { this.studentId = studentId; }
        public int getAttemptNo() { return attemptNo; }
        public void setAttemptNo(int attemptNo) { this.attemptNo = attemptNo; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public BigDecimal getCompleteness() { return completeness; }
        public void setCompleteness(BigDecimal completeness) { this.completeness = completeness; }
        public OffsetDateTime getSubmittedAt() { return submittedAt; }
        public void setSubmittedAt(OffsetDateTime submittedAt) { this.submittedAt = submittedAt; }
        public int getViewCount() { return viewCount; }
        public void setViewCount(int viewCount) { this.viewCount = viewCount; }
        public OffsetDateTime getLastViewedAt() { return lastViewedAt; }
        public void setLastViewedAt(OffsetDateTime lastViewedAt) { this.lastViewedAt = lastViewedAt; }
    }

    class AnswerItemEntity {
        private long answerItemId;
        private long answerId;
        private String itemType;
        private int seqNo;
        private Integer charStart;
        private Integer charEnd;
        private String labelL1;
        private String labelL2;
        private String relType;
        private String fromSeq;
        private String toSeq;

        public long getAnswerItemId() { return answerItemId; }
        public void setAnswerItemId(long answerItemId) { this.answerItemId = answerItemId; }
        public long getAnswerId() { return answerId; }
        public void setAnswerId(long answerId) { this.answerId = answerId; }
        public String getItemType() { return itemType; }
        public void setItemType(String itemType) { this.itemType = itemType; }
        public int getSeqNo() { return seqNo; }
        public void setSeqNo(int seqNo) { this.seqNo = seqNo; }
        public Integer getCharStart() { return charStart; }
        public void setCharStart(Integer charStart) { this.charStart = charStart; }
        public Integer getCharEnd() { return charEnd; }
        public void setCharEnd(Integer charEnd) { this.charEnd = charEnd; }
        public String getLabelL1() { return labelL1; }
        public void setLabelL1(String labelL1) { this.labelL1 = labelL1; }
        public String getLabelL2() { return labelL2; }
        public void setLabelL2(String labelL2) { this.labelL2 = labelL2; }
        public String getRelType() { return relType; }
        public void setRelType(String relType) { this.relType = relType; }
        public String getFromSeq() { return fromSeq; }
        public void setFromSeq(String fromSeq) { this.fromSeq = fromSeq; }
        public String getToSeq() { return toSeq; }
        public void setToSeq(String toSeq) { this.toSeq = toSeq; }
    }

    class ComparisonEntity {
        private long comparisonId;
        private long answerId;
        private long sampleVersionId;
        private String propCounts;
        private String relCounts;
        private OffsetDateTime computedAt;

        public long getComparisonId() { return comparisonId; }
        public void setComparisonId(long comparisonId) { this.comparisonId = comparisonId; }
        public long getAnswerId() { return answerId; }
        public void setAnswerId(long answerId) { this.answerId = answerId; }
        public long getSampleVersionId() { return sampleVersionId; }
        public void setSampleVersionId(long sampleVersionId) { this.sampleVersionId = sampleVersionId; }
        public String getPropCounts() { return propCounts; }
        public void setPropCounts(String propCounts) { this.propCounts = propCounts; }
        public String getRelCounts() { return relCounts; }
        public void setRelCounts(String relCounts) { this.relCounts = relCounts; }
        public OffsetDateTime getComputedAt() { return computedAt; }
        public void setComputedAt(OffsetDateTime computedAt) { this.computedAt = computedAt; }
    }

    class ComparisonItemEntity {
        private long cmpItemId;
        private long comparisonId;
        private String itemType;
        private String answerRef;
        private String keyRef;
        private String conclusion;
        private String explanationRef;

        public long getCmpItemId() { return cmpItemId; }
        public void setCmpItemId(long cmpItemId) { this.cmpItemId = cmpItemId; }
        public long getComparisonId() { return comparisonId; }
        public void setComparisonId(long comparisonId) { this.comparisonId = comparisonId; }
        public String getItemType() { return itemType; }
        public void setItemType(String itemType) { this.itemType = itemType; }
        public String getAnswerRef() { return answerRef; }
        public void setAnswerRef(String answerRef) { this.answerRef = answerRef; }
        public String getKeyRef() { return keyRef; }
        public void setKeyRef(String keyRef) { this.keyRef = keyRef; }
        public String getConclusion() { return conclusion; }
        public void setConclusion(String conclusion) { this.conclusion = conclusion; }
        public String getExplanationRef() { return explanationRef; }
        public void setExplanationRef(String explanationRef) { this.explanationRef = explanationRef; }
    }
}
