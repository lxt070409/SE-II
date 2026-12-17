package com.xilitai.annotation.mapper;

import com.xilitai.annotation.dto.AnnotationRequests.Round;
import com.xilitai.task.vo.AssignmentVO.ReviewAssignment;
import org.apache.ibatis.annotations.Mapper;
import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface AnnotationSubmissionMapper {
    record Entry(long submissionId, long docId, Round round, int version, String status,
                 long submittedBy, LocalDateTime submittedAt) {}
    record Pending(long docId, Round round, String uniformTextVersion, int submittedCount,
                   LocalDateTime latestSubmittedAt) {}

    int insertSnapshot(long draftId, long actor, int version, String snapshot);
    Entry findByCurrentRound(long draftId, long actor, Round round);
    int updateWithdrawn(long draftId, long actor, long submissionId, Round round);
    int updateStatus(long draftId, long actor, int version, String from, String to);
    void insertAudit(long actor, String action, String targetType, long targetId, String detail);
    List<Long> findByFrozenDocuments(List<Long> docIds);
    List<Pending> findByPending(List<ReviewAssignment> scope, long offset, int size);
    long findByPendingCount(List<ReviewAssignment> scope);
}
