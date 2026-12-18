package com.xilitai.adjudication.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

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
                       @Param("memberKeys") String memberKeys,
                       @Param("comment") String comment,
                       @Param("decidedBy") long decidedBy);

    /**
     * 该文书是否已有定稿快照。
     */
    int countFreeze(@Param("docId") long docId);

    /**
     * 某一轮已定稿的命题集版本 ID；该轮尚未定稿时返回 null。
     */
    Long findFinalVersionId(@Param("docId") long docId, @Param("round") int round);

    /**
     * 已发布统一切分的区间（按 seq_no 升序）。
     */
    List<PublishedSegment> listPublishedSegments(@Param("docId") long docId);

    /**
     * 新建一条已定稿的命题集版本；自增主键回填到参数 map 的 propSetVersionId。
     */
    int insertPropSetVersion(Map<String, Object> param);

    /**
     * 写入一条定稿命题。
     */
    int insertFinalProposition(@Param("propSetVersionId") long propSetVersionId,
                               @Param("segmentId") Long segmentId,
                               @Param("seqNo") int seqNo,
                               @Param("charStart") int charStart,
                               @Param("charEnd") int charEnd,
                               @Param("labelL1") String labelL1,
                               @Param("labelL2") String labelL2,
                               @Param("textDigest") String textDigest,
                               @Param("sourceAnnotatorId") Long sourceAnnotatorId);

    /**
     * 写入一条定稿关系。
     */
    int insertFinalRelation(@Param("propSetVersionId") long propSetVersionId,
                            @Param("relType") String relType,
                            @Param("fromRef") String fromRef,
                            @Param("toRef") String toRef,
                            @Param("formalExpr") String formalExpr,
                            @Param("isNested") boolean isNested,
                            @Param("directionLocked") boolean directionLocked);

    /**
     * 写入定稿快照；自增主键回填到参数 map 的 freezeId。
     */
    int insertFreezeSnapshot(Map<String, Object> param);

    /**
     * 写跨域审计留痕。
     */
    int insertAudit(@Param("actorId") long actorId,
                    @Param("action") String action,
                    @Param("targetType") String targetType,
                    @Param("targetId") String targetId,
                    @Param("detail") String detail);

    /** 已发布统一切分的一个区间。 */
    record PublishedSegment(long segmentId, int seqNo, int charStart, int charEnd) {
    }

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
                        String comment,
                        String memberKeys) {

        public DecisionRow(String itemKey, String decision, String sourceRef, String mergedText,
                           String labelCode, String relationType, String subjectKey, String objectKey,
                           String comment) {
            this(itemKey, decision, sourceRef, mergedText, labelCode, relationType, subjectKey, objectKey,
                    comment, null);
        }
    }
}
