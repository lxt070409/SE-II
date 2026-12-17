package com.xilitai.annotation.service;

import com.xilitai.annotation.dto.AnnotationRequests.*;
import com.xilitai.annotation.dto.AnnotationResponses.ReviewDocument;
import com.xilitai.annotation.mapper.AnnotationRoundMapper;
import com.xilitai.annotation.mapper.AnnotationSubmissionMapper;
import com.xilitai.annotation.mapper.AnnotationWorkspaceMapper;
import com.xilitai.annotation.mapper.AnnotationWorkspaceMapper.*;
import com.xilitai.common.security.AuthUserContext;
import com.xilitai.task.vo.AssignmentVO.Annotator;
import com.xilitai.task.vo.AssignmentVO.ReviewAssignment;
import com.xilitai.annotation.mapper.AnnotationRoundMapper.PublishedRef;
import com.xilitai.common.web.BusinessException;
import com.xilitai.common.web.ErrorCode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;

/** 供 C 的裁定事务调用。由责任裁定者发布统一切分、确认冻结结果，B 不自行决定裁定结论。 */
@Service
@Transactional
public class AnnotationRoundService {
    private final AnnotationRoundMapper rounds;
    private final AnnotationWorkspaceMapper drafts;
    private final AnnotationSubmissionMapper submissions;
    private final AnnotationWorkspaceService workspace;
    private final AnnotationData data;
    private final AnnotationAccess security;

    public AnnotationRoundService(AnnotationRoundMapper rounds, AnnotationWorkspaceMapper drafts,
            AnnotationSubmissionMapper submissions, AnnotationWorkspaceService workspace,
            AnnotationData data, AnnotationAccess security) {
        this.rounds = rounds;
        this.drafts = drafts;
        this.submissions = submissions;
        this.workspace = workspace;
        this.data = data;
        this.security = security;
    }

    public record Candidate(long annotatorId, int version, List<Segment> segments) {}
    private record Range(int start, int end) {
        Range(Segment s) { this(s.charStart(), s.charEnd()); }
    }
    private record Review(Source doc, List<Annotator> owners) {}
    private record Cut(long draftId, Candidate candidate) {}

    private Review review(AuthUserContext user, long docId) {
        Source doc = workspace.source(user, null, docId, "ADJUDICATOR", true);
        List<Annotator> owners = security.annotators(doc.document());
        if (owners.stream().anyMatch(a -> a.assigneeId() == user.userId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        if (owners.size() < 2) throw invalid("文书须分配给至少两名标注员");
        if (!"ACTIVE".equals(doc.document().status()) || doc.freezeId() != null) {
            throw invalid("当前文书不能发布切分或换轮");
        }
        AnnotationDraftValidator.validateRange(doc.document().textSnapshot(), doc.document().charStart(), doc.document().charEnd());
        return new Review(doc, owners);
    }

    private Draft personal(Source doc, Annotator owner) {
        Draft draft = drafts.findByDraftOwner(doc.document().docId(), owner.assigneeId());
        if (draft == null || draft.round() != Round.PROPOSITION
                || owner.assignmentId() != draft.assignmentId()
                || !draft.guideVersion().equals(doc.document().guideVersion())) {
            throw invalid("尚未收齐对应版本的命题轮草稿");
        }
        return draft;
    }

    /** 当前裁定责任人负责的全部在办文书，含尚未提交、尚无统一切分的文书。 */
    @Transactional(readOnly = true)
    public List<ReviewDocument> reviewDocuments(AuthUserContext user, Long taskId, String cause) {
        var assigned = security.reviewAssignments(user, taskId, cause == null ? null : cause.strip());
        if (assigned.isEmpty()) return List.of();
        var byDoc = assigned.stream().collect(java.util.stream.Collectors.groupingBy(
                ReviewAssignment::docId, LinkedHashMap::new, java.util.stream.Collectors.toList()));
        var published = rounds.findPublishedByDocIds(new ArrayList<>(byDoc.keySet())).stream()
                .collect(java.util.stream.Collectors.toMap(PublishedRef::docId, PublishedRef::segmentVersionId));
        return byDoc.values().stream().map(owners -> {
            ReviewAssignment first = owners.get(0);
            return new ReviewDocument(first.taskId(), first.docId(), first.caseNo(), first.cause(),
                    owners.size(), published.get(first.docId()));
        }).toList();
    }

    /** 只提供切分坐标，个人命题、标签和关系仍隔离。 */
    public List<Candidate> candidates(AuthUserContext user, long docId) {
        Review review = review(user, docId);
        if (review.doc().publishedId() != null) throw invalid("统一切分已经发布");
        return cuts(review).stream().map(Cut::candidate).toList();
    }

    private List<Cut> cuts(Review review) {
        return review.owners().stream().map(owner -> {
            Draft draft = personal(review.doc(), owner);
            if (!"DRAFT".equals(draft.status())) throw invalid("当前轮次不可发布切分");
            var segments = List.of(data.decode(draft.segmentsJson(), Segment[].class));
            return new Cut(draft.draftId(), new Candidate(owner.assigneeId(), draft.version(), segments));
        }).toList();
    }

    /** 一致率只供裁定者参考，不自动选取版本。 */
    public static BigDecimal agreement(List<Segment> first, List<Segment> second) {
        Set<Range> ranges = new HashSet<>();
        first.forEach(s -> ranges.add(new Range(s)));
        long matches = second.stream().map(Range::new).filter(ranges::remove).count();
        int denominator = Math.max(first.size(), second.size());
        return denominator == 0 ? BigDecimal.ZERO : BigDecimal.valueOf(matches * 100)
                .divide(BigDecimal.valueOf(denominator), 2, RoundingMode.HALF_UP);
    }

    public long publish(AuthUserContext user, long docId, Map<Long, Integer> expected, List<Segment> chosen) {
        Review review = review(user, docId);
        Source doc = review.doc();
        if (doc.publishedId() != null || doc.finalPropositionId() != null) throw invalid("统一切分已锁定");
        var draftsToAlign = cuts(review);
        var cuts = draftsToAlign.stream().map(Cut::candidate).toList();
        if (expected.size() != cuts.size() || cuts.stream().anyMatch(c ->
                !Objects.equals(expected.get(c.annotatorId()), c.version()))) throw invalid("切分已变化，请重新比对");
        AnnotationDraftValidator.validateSegments(chosen, doc.document().textSnapshot(), doc.document().charStart(), doc.document().charEnd());
        // 设计只定义两人一致率，超过两人时由调用方逐对展示，不自行求平均。
        BigDecimal percent = cuts.size() == 2 ? agreement(cuts.get(0).segments(), cuts.get(1).segments()) : null;
        rounds.insertPublication(docId, doc.document().guideVersion(), user.userId(), percent);
        long id = rounds.findByPublishedDoc(docId);
        rounds.insertSegments(id, user.userId(), chosen);
        List<Segment> unified = drafts.findByPublishedSegments(id, true);
        String encoded = data.encode(unified);
        for (Cut cut : draftsToAlign) {
            Candidate candidate = cut.candidate();
            if (rounds.updateAlignment(cut.draftId(), candidate.version(), encoded, id, user.userId()) != 1) {
                throw invalid("个人草稿已变化");
            }
            alignPropositions(cut.draftId(), candidate.segments(), unified);
        }
        submissions.insertAudit(user.userId(), "SEGMENT_PUBLISH", "SEGMENT_VERSION", id,
                data.encode(Map.of("docId", docId, "versions", expected)));
        return id;
    }

    /** 只保留范围未变的标注，改变过的片段需重新标注，原行保留撤销痕迹。 */
    private void alignPropositions(long draftId, List<Segment> old, List<Segment> unified) {
        Map<String, Range> before = new HashMap<>();
        old.forEach(s -> before.put(s.id(), new Range(s)));
        Map<Range, String> after = new HashMap<>();
        unified.forEach(s -> after.put(new Range(s), s.id()));
        List<Proposition> keep = new ArrayList<>();
        for (var p : drafts.findByPropositions(draftId)) {
            String segment = after.get(before.get(p.segmentId()));
            if (segment != null) {
                keep.add(new Proposition(p.id(), p.code(), segment, p.text(), p.labelCode(), p.subLabelCode()));
            }
        }
        drafts.updateRevokedPropositions(draftId);
        if (!keep.isEmpty()) drafts.insertPropositions(draftId, keep);
    }

    /** C 在同一事务中写好第一轮冻结命题集后调用。不得以任何个人提交替代冻结结果。 */
    public void openRelations(AuthUserContext user, long docId, long frozenVersion) {
        Review review = review(user, docId);
        Source doc = review.doc();
        if (!Objects.equals(doc.finalPropositionId(), frozenVersion) || doc.publishedId() == null) {
            throw invalid("请先确认已发布的切分和第一轮冻结命题集");
        }
        var segments = drafts.findByPublishedSegments(doc.publishedId(), true);
        var canonical = frozenPropositions(doc, frozenVersion, segments);
        for (Annotator owner : review.owners()) {
            Draft draft = personal(doc, owner);
            var entry = submissions.findByCurrentRound(draft.draftId(), owner.assigneeId(), Round.PROPOSITION);
            if (entry == null || !Objects.equals(draft.uniformTextVersion(), doc.publishedId().toString())
                    || rounds.updateRelationRound(draft.draftId(), draft.version(), data.encode(segments), user.userId()) != 1) {
                throw invalid("命题轮仍有未提交或版本不匹配的标注");
            }
            if (!"ADJUDICATED".equals(entry.status()) && rounds.updateAdjudicated(draft.draftId()) != 1) {
                throw invalid("命题轮提交状态已变化");
            }
            drafts.updateRevokedPropositions(draft.draftId());
            drafts.insertPropositions(draft.draftId(), canonical);
            drafts.updateRevokedRelations(draft.draftId());
        }
        submissions.insertAudit(user.userId(), "ANNOTATION_OPEN_RELATION", "PROP_SET_VERSION", frozenVersion,
                data.encode(Map.of("docId", docId)));
    }

    private List<Proposition> frozenPropositions(Source doc, long version, List<Segment> segments) {
        Map<Range, String> byRange = new HashMap<>();
        segments.forEach(s -> byRange.put(new Range(s), s.id()));
        var labels = workspace.labels(doc);
        List<Proposition> result = new ArrayList<>();
        for (var p : rounds.findByFrozenVersion(version, doc.document().guideVersion())) {
            String sid = byRange.remove(new Range(p.charStart(), p.charEnd()));
            if (sid == null || (p.segmentId() != null && !sid.equals("u_" + p.segmentId()))
                    || p.seqNo() != result.size() + 1) throw invalid("冻结命题与统一切分或编号不一致");
            var item = new Proposition("fp_" + p.propId(), "P" + p.seqNo(), sid,
                    doc.document().textSnapshot().substring(p.charStart(), p.charEnd()), p.label(), p.subLabel());
            if (AnnotationDraftValidator.labelError(item, labels, true) != null) throw invalid("冻结命题标签不合法");
            result.add(item);
        }
        if (result.isEmpty() || !byRange.isEmpty()) throw invalid("冻结命题未覆盖统一切分");
        return result;
    }

    private static BusinessException invalid(String message) {
        return new BusinessException(ErrorCode.ADJUDICATION_STATUS_INVALID, message);
    }
}
