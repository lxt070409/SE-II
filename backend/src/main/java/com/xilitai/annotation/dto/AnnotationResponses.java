package com.xilitai.annotation.dto;

import com.xilitai.annotation.dto.AnnotationRequests.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

public final class AnnotationResponses {
    private AnnotationResponses() {}

    public record Label(String code, String displayName, int level, String parentCode, String category, int sortNo) {}
    public record Segments(int version, List<Segment> segments) {}
    public record Propositions(int version, List<Proposition> propositions) {}
    public record Relations(int version, List<Relation> relations) {}

    public record Workbench(long taskId, long docId, long assignmentId, String guideVersion,
                            String docVersion, String uniformTextVersion, String textSnapshot,
                            int charStart, int charEnd, Round round, int version,
                            boolean readOnly, Long activeSubmissionId, boolean relationsEditable,
                            List<Label> labels, List<Segment> segments,
                            List<Proposition> propositions, List<Relation> relations) {}

    public record Submission(long submissionId, long docId, Round round, int version, String status,
                             long submittedBy, OffsetDateTime submittedAt) {}
    public record SubmissionResult(Submission submission, int version) {}
    public record Issue(String kind, String id, String message) {}
    public record Issues(List<Issue> issues) {}
    public record QueueItem(long taskId, long docId, String caseNo, String cause, Round round,
                            String uniformTextVersion, int submittedCount, int assignedCount,
                            OffsetDateTime latestSubmittedAt) {}
    public record QueuePage(List<QueueItem> items, long total, int page, int size) {}

    public record SegmentationCandidate(long annotatorId, int version, List<Segment> segments) {}
    public record SegmentationCandidates(long docId, BigDecimal consistency, List<SegmentationCandidate> candidates) {}
    public record PublishedSegmentation(long docId, long segmentVersionId) {}
    public record ReviewDocument(long taskId, long docId, String caseNo, String cause, int annotatorCount,
                                 Long segmentVersionId) {}
    public record ReviewDocuments(List<ReviewDocument> items) {}
}
