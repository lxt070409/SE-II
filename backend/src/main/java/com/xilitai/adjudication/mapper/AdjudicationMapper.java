package com.xilitai.adjudication.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 裁定域数据访问（UC-13～15）。
 *
 * <p>只读取授权分配内的有效提交快照，以及该文书已有的裁定结论与冻结状态。</p>
 */
@Mapper
public interface AdjudicationMapper {

    /**
     * 某文书当前有效的提交快照（跨标注者、跨版本）。
     */
    List<SubmissionRow> listSubmissions(@Param("docId") long docId);

    /**
     * 某一轮已落库的裁定结论。
     */
    List<DecisionRow> listDecisions(@Param("docId") long docId,
                                    @Param("round") int round,
                                    @Param("itemType") String itemType);

    /**
     * 写入或覆盖一条裁定结论。
     */
    int upsertDecision(@Param("docId") long docId,
                       @Param("round") int round,
                       @Param("itemType") String itemType,
                       @Param("itemKey") String itemKey,
                       @Param("decision") String decision,
                       @Param("sourceRef") String sourceRef,
                       @Param("mergedText") String mergedText,
                       @Param("labelCode") String labelCode,
                       @Param("relationType") String relationType,
                       @Param("subjectKey") String subjectKey,
                       @Param("objectKey") String objectKey,
                       @Param("comment") String comment,
                       @Param("decidedBy") long decidedBy);

    /**
     * 该文书是否已有定稿快照。
     */
    int countFreeze(@Param("docId") long docId);

    /** 有效提交快照一行（对应 v_annotation_submission 的列集）。 */
    record SubmissionRow(long submissionId,
                         long taskId,
                         long docId,
                         long annotatorId,
                         String annotatorName,
                         String roundType,
                         int version,
                         String snapshotJson,
                         LocalDateTime submittedAt) {
    }

    /** 已落库的一条裁定结论。 */
    record DecisionRow(String itemKey,
                       String decision,
                       String sourceRef,
                       String mergedText,
                       String labelCode,
                       String relationType,
                       String subjectKey,
                       String objectKey,
                       String comment) {
    }
}
