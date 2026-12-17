package com.xilitai.annotation.service;

import com.xilitai.annotation.dto.AnnotationRequests.*;
import com.xilitai.annotation.dto.AnnotationResponses.*;
import com.xilitai.annotation.mapper.AnnotationWorkspaceMapper;
import com.xilitai.annotation.mapper.AnnotationWorkspaceMapper.*;
import com.xilitai.common.security.AuthUserContext;
import com.xilitai.task.vo.AssignmentVO.AnnotationDocument;
import com.xilitai.common.web.BusinessException;
import com.xilitai.common.web.ErrorCode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;

@Service
@Transactional(readOnly = true)
public class AnnotationWorkspaceService {
    private final AnnotationWorkspaceMapper mapper;
    private final AnnotationDraftService versions;
    private final AnnotationAccess security;
    private final AnnotationData data;
    private final AnnotationLabelAudit audit;

    public AnnotationWorkspaceService(AnnotationWorkspaceMapper mapper, AnnotationDraftService versions,
                                      AnnotationAccess security, AnnotationData data, AnnotationLabelAudit audit) {
        this.audit = audit;
        this.mapper = mapper;
        this.versions = versions;
        this.security = security;
        this.data = data;
    }

    record Context(Source doc, Draft draft) {
        int version() { return draft == null ? 0 : draft.version(); }
        Round round() { return draft == null ? Round.PROPOSITION : draft.round(); }
    }

    /** 分域读取 A 的文书、C 的定稿标记和 B 的版本信息，写事务按相同顺序加锁。 */
    Source source(AuthUserContext user, Long taskId, long docId, String role, boolean writing) {
        var document = security.document(user, taskId, docId, role, writing);
        return new Source(document, mapper.findByFreeze(docId, writing),
                mapper.findByPublication(docId, document.guideVersion(), writing),
                mapper.findByFinalPropositions(docId, writing));
    }

    private Source authorize(AuthUserContext user, Long taskId, long docId, boolean writing) {
        Source doc = source(user, taskId, docId, "ANNOTATOR", writing);
        AnnotationDocument document = doc.document();
        if (writing && doc.freezeId() != null) throw new BusinessException(ErrorCode.ADJUDICATION_STATUS_INVALID);
        if (!"ACTIVE".equals(document.status()) && (writing || !"FROZEN".equals(document.status()))) {
            throw new BusinessException(ErrorCode.TASK_STATUS_INVALID);
        }
        AnnotationDraftValidator.validateRange(document.textSnapshot(), document.charStart(), document.charEnd());
        return doc;
    }

    private Context load(Source doc, long userId) {
        AnnotationDocument document = doc.document();
        Draft draft = mapper.findByDraftOwner(document.docId(), userId);
        if (draft != null && (draft.assignmentId() != document.assignmentId()
                || !draft.guideVersion().equals(document.guideVersion()))) {
            throw new BusinessException(ErrorCode.TASK_STATUS_INVALID, "分配或指南版本已变更");
        }
        return new Context(doc, draft);
    }

    private Context read(AuthUserContext user, Long taskId, long docId) {
        Source doc = authorize(user, taskId, docId, false);
        return load(doc, user.userId());
    }

    /** 只在首次写入时建草稿。版本、轮次检查和集合替换在同一事务内，任一步失败均回滚。 */
    private Context edit(AuthUserContext user, long docId, int expected, Round round) {
        Source doc = authorize(user, null, docId, true);
        mapper.insertIfAbsent(doc, user.userId(), data.encode(initial(doc, true)));
        versions.advanceVersion(docId, user.userId(), expected);
        Context ctx = load(doc, user.userId());
        requireRound(ctx, round);
        return ctx;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    Context lock(AuthUserContext user, long docId, int expected, Round submitting) {
        Source doc = authorize(user, null, docId, true);
        if (submitting != null) mapper.insertIfAbsent(doc, user.userId(), data.encode(initial(doc, true)));
        versions.lockVersion(docId, user.userId(), expected);
        Context ctx = load(doc, user.userId());
        requireRound(ctx, submitting == null ? ctx.round() : submitting);
        return ctx;
    }

    private void requireRound(Context ctx, Round round) {
        if (ctx.round() != round || (round == Round.PROPOSITION && ctx.doc().finalPropositionId() != null)
                || (round == Round.RELATION && ctx.doc().finalPropositionId() == null)) {
            throw new BusinessException(ErrorCode.TASK_STATUS_INVALID, "当前轮次禁止此操作");
        }
    }

    List<Label> labels(Source doc) {
        AnnotationDocument document = doc.document();
        // 发布后的任务读取 A 冻结的明细。早期种子数据仅有 codes，按快照限定回查范围。
        if (document.labelSnapshot() == null) throw new BusinessException(ErrorCode.TASK_STATUS_INVALID, "任务缺少标签快照");
        var snapshot = data.decode(document.labelSnapshot(), AnnotationData.Snapshot.class);
        if (snapshot.labels() != null) return snapshot.labels();
        if (snapshot.codes() == null) throw new BusinessException(ErrorCode.TASK_STATUS_INVALID, "任务标签快照不完整");
        return mapper.findByTaskLabels(document.taskId()).stream().filter(l -> snapshot.codes().contains(l.code())).toList();
    }

    private List<Segment> initial(Source doc, boolean writing) {
        if (doc.publishedId() != null) return mapper.findByPublishedSegments(doc.publishedId(), writing);
        return List.of(new Segment("s1", doc.document().charStart(), doc.document().charEnd()));
    }

    private List<Segment> segments(Context ctx) {
        return ctx.draft() == null ? initial(ctx.doc(), false) : List.of(data.decode(ctx.draft().segmentsJson(), Segment[].class));
    }

    private List<Proposition> propositions(Context ctx) {
        return ctx.draft() == null ? List.of() : mapper.findByPropositions(ctx.draft().draftId());
    }

    private List<Relation> relations(Context ctx) {
        return ctx.draft() == null ? List.of() : mapper.findByRelations(ctx.draft().draftId()).stream()
                .map(data::fromRow).toList();
    }

    public Workbench workbench(AuthUserContext user, long taskId, long docId) {
        return workbench(read(user, taskId, docId));
    }

    Workbench workbench(Context ctx) {
        Source doc = ctx.doc();
        AnnotationDocument document = doc.document();
        Draft draft = ctx.draft();
        Round expectedRound = doc.finalPropositionId() == null ? Round.PROPOSITION : Round.RELATION;
        boolean active = "ACTIVE".equals(document.status()) && doc.freezeId() == null && ctx.round() == expectedRound;
        boolean readOnly = !active || (draft != null && !"DRAFT".equals(draft.status()));
        Long submission = active && draft != null && "SUBMITTED".equals(draft.status())
                ? draft.activeSubmissionId() : null;
        if (submission != null && mapper.findByDecision(document.docId(), ctx.round().number(), false) != null) {
            submission = null;
        }
        return new Workbench(document.taskId(), document.docId(), document.assignmentId(),
                document.guideVersion(), document.docVersion(),
                draft == null ? Objects.toString(doc.publishedId(), null) : draft.uniformTextVersion(),
                document.textSnapshot(), document.charStart(), document.charEnd(),
                ctx.round(), ctx.version(), readOnly, submission, !readOnly && ctx.round() == Round.RELATION,
                labels(doc), segments(ctx), propositions(ctx), relations(ctx));
    }

    public Segments listSegments(AuthUserContext user, long docId) {
        var ctx = read(user, null, docId);
        return new Segments(ctx.version(), segments(ctx));
    }

    public Propositions listPropositions(AuthUserContext user, long docId) {
        var ctx = read(user, null, docId);
        return new Propositions(ctx.version(), propositions(ctx));
    }

    public Relations listRelations(AuthUserContext user, long docId) {
        var ctx = read(user, null, docId);
        return new Relations(ctx.version(), relations(ctx));
    }

    @Transactional
    public Segments saveSegments(AuthUserContext user, long docId, SaveSegments request) {
        var ctx = edit(user, docId, request.expectedVersion(), Round.PROPOSITION);
        Source doc = ctx.doc();
        AnnotationDocument document = doc.document();
        if (doc.publishedId() != null) {
            throw new BusinessException(ErrorCode.TASK_STATUS_INVALID, "统一切分已发布，不能再修改切分");
        }
        AnnotationDraftValidator.validateDraftSegments(request.segments(), document.textSnapshot(), document.charStart(), document.charEnd());
        mapper.updateSegments(ctx.draft().draftId(), data.encode(request.segments()));
        return new Segments(ctx.version(), request.segments());
    }

    @Transactional
    public Propositions savePropositions(AuthUserContext user, long docId, SavePropositions request) {
        var ctx = edit(user, docId, request.expectedVersion(), Round.PROPOSITION);
        var rows = request.propositions();
        AnnotationDraftValidator.validatePropositions(rows, segments(ctx), labels(ctx.doc()));
        long id = ctx.draft().draftId();
        audit.record(user.userId(), id, ctx.version(), propositions(ctx), rows);
        mapper.updateRevokedPropositions(id);
        if (!rows.isEmpty()) mapper.insertPropositions(id, rows);
        return new Propositions(ctx.version(), rows);
    }

    @Transactional
    public Relations saveRelations(AuthUserContext user, long docId, SaveRelations request) {
        var ctx = edit(user, docId, request.expectedVersion(), Round.RELATION);
        AnnotationDraftValidator.validateRelations(request.relations(), propositions(ctx), labels(ctx.doc()));
        long id = ctx.draft().draftId();
        mapper.updateRevokedRelations(id);
        if (!request.relations().isEmpty()) {
            mapper.insertRelations(id, request.relations().stream().map(data::toRow).toList());
        }
        return new Relations(ctx.version(), request.relations());
    }
}
