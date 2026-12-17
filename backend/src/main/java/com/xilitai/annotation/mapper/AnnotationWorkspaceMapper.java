package com.xilitai.annotation.mapper;

import com.xilitai.annotation.dto.AnnotationRequests.*;
import com.xilitai.annotation.dto.AnnotationResponses.Label;
import com.xilitai.task.vo.AssignmentVO.AnnotationDocument;
import org.apache.ibatis.annotations.Mapper;
import java.util.List;

/** 先限定任务、文书与本人分配，再用所得 draftId 操作子表。 */
@Mapper
public interface AnnotationWorkspaceMapper {
    record Source(AnnotationDocument document, Long freezeId, Long publishedId, Long finalPropositionId) {}

    record Draft(long draftId, long assignmentId, String guideVersion, String uniformTextVersion,
                 Round round, String status, int version, String segmentsJson, Long activeSubmissionId) {}

    record RelationRow(String id, String code, RelationType type, Kind fromKind, String fromId,
                       Kind toKind, String toId, String membersJson) {}

    Long findByFreeze(long docId, boolean writing);
    Long findByPublication(long docId, String guide, boolean writing);
    Long findByFinalPropositions(long docId, boolean writing);
    Long findByDecision(long docId, int round, boolean writing);
    List<Segment> findByPublishedSegments(long publishedId, boolean writing);
    List<Label> findByTaskLabels(long taskId);
    Draft findByDraftOwner(long docId, long userId);
    void insertIfAbsent(Source doc, long userId, String segments);
    void updateSegments(long draftId, String segments);

    List<Proposition> findByPropositions(long draftId);
    void updateRevokedPropositions(long draftId);
    void insertPropositions(long draftId, List<Proposition> rows);

    List<RelationRow> findByRelations(long draftId);
    void updateRevokedRelations(long draftId);
    void insertRelations(long draftId, List<RelationRow> rows);
}
