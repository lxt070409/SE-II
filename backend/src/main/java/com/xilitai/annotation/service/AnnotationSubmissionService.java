package com.xilitai.annotation.service;

import com.xilitai.annotation.dto.AnnotationRequests.*;
import com.xilitai.annotation.dto.AnnotationResponses.*;
import com.xilitai.annotation.mapper.AnnotationSubmissionMapper;
import com.xilitai.annotation.mapper.AnnotationSubmissionMapper.*;
import com.xilitai.annotation.mapper.AnnotationWorkspaceMapper;
import com.xilitai.annotation.service.AnnotationWorkspaceService.Context;
import com.xilitai.common.security.AuthUserContext;
import com.xilitai.task.vo.AssignmentVO.ReviewAssignment;
import com.xilitai.common.web.BusinessException;
import com.xilitai.common.web.ErrorCode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.HashSet;
import java.util.stream.Collectors;

@Service
public class AnnotationSubmissionService {
    private static final ZoneOffset ZONE = ZoneOffset.ofHours(8);
    private final AnnotationSubmissionMapper mapper;
    private final AnnotationWorkspaceMapper drafts;
    private final AnnotationWorkspaceService workspace;
    private final AnnotationData data;
    private final AnnotationAccess security;

    public AnnotationSubmissionService(AnnotationSubmissionMapper mapper, AnnotationWorkspaceMapper drafts,
                                       AnnotationWorkspaceService workspace, AnnotationData data, AnnotationAccess security) {
        this.mapper = mapper;
        this.drafts = drafts;
        this.workspace = workspace;
        this.data = data;
        this.security = security;
    }

    @Transactional
    public SubmissionResult submit(AuthUserContext user, long docId, Submit request) {
        Context ctx = workspace.lock(user, docId, request.expectedVersion(), request.round());
        long actor = user.userId();
        long id = ctx.draft().draftId();
        if (!"DRAFT".equals(ctx.draft().status())) throw new BusinessException(ErrorCode.TASK_STATUS_INVALID);
        Workbench draft = workspace.workbench(ctx);
        Long published = ctx.doc().publishedId();
        AnnotationSubmissionValidator.validate(draft, published,
                published == null ? List.of() : drafts.findByPublishedSegments(published, true));

        // 快照保留提交前的版本；外层版本表示提交成功后的只读草稿。
        String snapshot = data.encode(Map.of("textSnapshot", draft.textSnapshot(), "charStart", draft.charStart(),
                "charEnd", draft.charEnd(), "segments", draft.segments(), "propositions", draft.propositions(),
                "relations", draft.relations()));
        if (mapper.insertSnapshot(id, actor, ctx.version(), snapshot) != 1) throw invalidState();
        Entry entry = mapper.findByCurrentRound(id, actor, ctx.round());
        if (entry == null) throw invalidState();
        return finish(ctx, actor, entry, true);
    }

    @Transactional
    public SubmissionResult withdraw(AuthUserContext user, long docId, Withdraw request) {
        Context ctx = workspace.lock(user, docId, request.expectedVersion(), null);
        long id = ctx.draft().draftId();
        long actor = user.userId();
        Entry entry = mapper.findByCurrentRound(id, actor, ctx.round());
        if (entry == null || entry.submissionId() != request.submissionId()) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "未找到本人当前轮次的提交");
        }
        if (!"SUBMITTED".equals(ctx.draft().status()) || !"SUBMITTED".equals(entry.status())
                || drafts.findByDecision(docId, ctx.round().number(), true) != null
                || mapper.updateWithdrawn(id, actor, entry.submissionId(), ctx.round()) != 1) {
            throw invalidState();
        }
        return finish(ctx, actor, entry, false);
    }

    private SubmissionResult finish(Context ctx, long actor, Entry entry, boolean submitting) {
        String draftStatus = submitting ? "SUBMITTED" : "DRAFT";
        if (mapper.updateStatus(ctx.draft().draftId(), actor, ctx.version(), ctx.draft().status(), draftStatus) != 1) {
            throw invalidState();
        }
        mapper.insertAudit(actor, submitting ? "ANNOTATION_SUBMIT" : "ANNOTATION_WITHDRAW", "ANNOTATION_SUBMISSION",
                entry.submissionId(), data.encode(Map.of("docId", entry.docId(), "round", ctx.round(),
                        "snapshotVersion", entry.version(), "draftVersion", ctx.version() + 1)));
        var submission = new Submission(entry.submissionId(), entry.docId(), entry.round(), entry.version(),
                submitting ? "SUBMITTED" : "WITHDRAWN", entry.submittedBy(), entry.submittedAt().atOffset(ZONE));
        return new SubmissionResult(submission, ctx.version() + 1);
    }

    private static BusinessException invalidState() {
        return new BusinessException(ErrorCode.ADJUDICATION_STATUS_INVALID);
    }

    @Transactional(readOnly = true)
    public QueuePage queue(AuthUserContext user, int page, int size, Long taskId, String cause) {
        var assigned = security.reviewAssignments(user, taskId, cause == null ? null : cause.strip());
        if (assigned.isEmpty()) return new QueuePage(List.of(), 0, page, size);
        var docIds = assigned.stream().map(ReviewAssignment::docId).distinct().toList();
        var frozen = new HashSet<>(mapper.findByFrozenDocuments(docIds));
        var scope = assigned.stream().filter(a -> !frozen.contains(a.docId())).toList();
        if (scope.isEmpty()) return new QueuePage(List.of(), 0, page, size);
        var byDoc = scope.stream().collect(Collectors.groupingBy(ReviewAssignment::docId));
        var rows = mapper.findByPending(scope, (page - 1L) * size, size).stream().map(row -> {
            var owners = byDoc.get(row.docId());
            var doc = owners.get(0);
            return new QueueItem(doc.taskId(), row.docId(), doc.caseNo(), doc.cause(), row.round(),
                    row.uniformTextVersion(), row.submittedCount(), owners.size(), row.latestSubmittedAt().atOffset(ZONE));
        }).toList();
        return new QueuePage(rows, mapper.findByPendingCount(scope), page, size);
    }
}
