package com.xilitai.adjudication.service;

import com.xilitai.adjudication.mapper.AdjudicationMapper;
import com.xilitai.adjudication.mapper.AdjudicationMapper.DecisionRow;
import com.xilitai.adjudication.mapper.AdjudicationMapper.PublishedSegment;
import com.xilitai.adjudication.mapper.AdjudicationMapper.SubmissionRow;
import com.xilitai.adjudication.mapper.FrozenSnapshotMapper;
import com.xilitai.adjudication.mapper.FrozenSnapshotMapper.FreezeSummaryRow;
import com.xilitai.adjudication.vo.ComparisonFormVO;
import com.xilitai.adjudication.vo.ComparisonItemVO;
import com.xilitai.adjudication.vo.ComparisonSummaryVO;
import com.xilitai.adjudication.vo.ComparisonVO;
import com.xilitai.adjudication.vo.ComparisonVersionVO;
import com.xilitai.adjudication.vo.FreezeSummaryVO;
import com.xilitai.adjudication.vo.IntervalCheckVO;
import com.xilitai.adjudication.vo.IntervalIssueVO;
import com.xilitai.common.security.AuthUserContext;
import com.xilitai.common.security.SecurityService;
import com.xilitai.common.web.BusinessException;
import com.xilitai.common.web.ErrorCode;
import com.xilitai.task.mapper.DocumentMapper;
import com.xilitai.task.model.DocumentRecord;
import com.xilitai.task.service.AssignmentService;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 多版本标注比对（UC-13，设计说明书 7.3 并排比对）。
 *
 * <p>比对只做条目对齐与分歧标记，不判定哪一版正确；裁定者据此逐条作出结论。</p>
 */
@Service
public class ComparisonService {

    /** 命题轮裁定中：第一轮命题尚未定稿。 */
    public static final String STAGE_PROPOSITION_ADJUDICATION = "PROPOSITION_ADJUDICATION";
    /** 命题已定稿、等待关系轮提交：第一轮命题已定稿但还没有关系轮提交。 */
    public static final String STAGE_AWAITING_RELATION_SUBMISSION = "AWAITING_RELATION_SUBMISSION";
    /** 关系轮裁定中：第一轮命题已定稿且已有关联轮提交。 */
    public static final String STAGE_RELATION_ADJUDICATION = "RELATION_ADJUDICATION";
    /** 文书已最终冻结。 */
    public static final String STAGE_FROZEN = "FROZEN";

    private final AdjudicationMapper adjudicationMapper;
    private final DocumentMapper documentMapper;
    private final AssignmentService assignmentService;
    private final SecurityService securityService;
    private final FrozenSnapshotMapper frozenSnapshotMapper;

    public ComparisonService(AdjudicationMapper adjudicationMapper, DocumentMapper documentMapper,
                             AssignmentService assignmentService, SecurityService securityService,
                             FrozenSnapshotMapper frozenSnapshotMapper) {
        this.adjudicationMapper = adjudicationMapper;
        this.documentMapper = documentMapper;
        this.assignmentService = assignmentService;
        this.securityService = securityService;
        this.frozenSnapshotMapper = frozenSnapshotMapper;
    }

    /** 一轮比对的内部结果，供裁定服务复用而不重复解析快照。 */
    public record AlignedRound(int round,
                               List<SubmissionRow> submissions,
                               List<ComparisonAligner.Input> inputs,
                               ComparisonAligner.Aligned aligned) {
    }

    /**
     * 由「无分歧自动采纳 + 已落库的命题轮裁定」结算出的候选最终命题。
     * 未裁定的分歧条目与 EXCLUDE 的条目不会出现在结果中。
     */
    public record ResolvedProposition(String itemKey, int charStart, int charEnd,
                                      String text, String labelCode) {
    }

    /**
     * 多版本标注比对（operationId: adjudication.compare）。
     *
     * <p>除条目比对外，还给出服务端当前阶段（stage）、本轮是否仍可裁定（adjudicable）、
     * 本轮剩余分歧数（remainingCount），以及命题轮的区间完整性检查（intervalCheck）。
     * 阶段的判定只看已落库的定稿状态，不依赖前端传入的 round。</p>
     */
    public ComparisonVO compare(AuthUserContext context, long docId, Integer round, boolean includeUnchanged) {
        securityService.requireRole(context, "ADJUDICATOR");
        DocumentRecord doc = documentMapper.findById(docId);
        if (doc == null) {
            throw new BusinessException(ErrorCode.DOCUMENT_NOT_FOUND);
        }
        assignmentService.requireActiveAssignment(doc.getTaskId(), docId, context.userId(), "ADJUDICATOR");

        List<SubmissionRow> submissions = adjudicationMapper.listSubmissions(docId);
        int targetRound = resolveRound(round, submissions);
        AlignedRound alignedRound = buildRound(targetRound, submissions);

        List<ComparisonAligner.Item> items = targetRound == 1
                ? alignedRound.aligned().propositions()
                : alignedRound.aligned().relations();
        int conflictItems = (int) items.stream().filter(ComparisonAligner.Item::conflict).count();
        int propositionConflicts = (int) alignedRound.aligned().propositions().stream()
                .filter(ComparisonAligner.Item::conflict).count();
        int relationConflicts = (int) alignedRound.aligned().relations().stream()
                .filter(ComparisonAligner.Item::conflict).count();

        List<ComparisonItemVO> itemVOs = new ArrayList<>();
        for (ComparisonAligner.Item item : items) {
            if (!item.conflict() && !includeUnchanged) {
                continue;
            }
            List<ComparisonFormVO> forms = new ArrayList<>();
            for (ComparisonAligner.Form form : item.forms()) {
                forms.add(new ComparisonFormVO(form.versionId(), form.present(), form.text(), form.labelCode(),
                        form.relationType(), form.subjectKey(), form.objectKey(), form.memberKeys()));
            }
            itemVOs.add(new ComparisonItemVO(item.itemKey(), item.itemType(), item.conflict(), forms));
        }

        List<ComparisonVersionVO> versions = new ArrayList<>();
        for (SubmissionRow row : alignedRound.submissions()) {
            versions.add(new ComparisonVersionVO(row.submissionId(), row.annotatorId(), row.annotatorName(),
                    targetRound, row.submittedAt()));
        }

        boolean frozen = adjudicationMapper.countFreeze(docId) > 0;
        boolean propositionFinalized = adjudicationMapper.findFinalVersionId(docId, 1) != null;
        boolean relationSubmitted = submissions.stream().anyMatch(s -> "RELATION".equals(s.roundType()));
        String stage;
        if (frozen) {
            stage = STAGE_FROZEN;
        } else if (!propositionFinalized) {
            stage = STAGE_PROPOSITION_ADJUDICATION;
        } else if (!relationSubmitted) {
            stage = STAGE_AWAITING_RELATION_SUBMISSION;
        } else {
            stage = STAGE_RELATION_ADJUDICATION;
        }
        boolean adjudicable = (STAGE_PROPOSITION_ADJUDICATION.equals(stage) && targetRound == 1)
                || (STAGE_RELATION_ADJUDICATION.equals(stage) && targetRound == 2);

        int remainingCount = 0;
        if (adjudicable) {
            Set<String> decided = new HashSet<>();
            for (DecisionRow row : adjudicationMapper.listDecisions(docId, targetRound,
                    targetRound == 1 ? "PROPOSITION" : "RELATION")) {
                decided.add(row.itemKey());
            }
            for (ComparisonAligner.Item item : items) {
                if (item.conflict() && !decided.contains(item.itemKey())) {
                    remainingCount++;
                }
            }
        }

        IntervalCheckVO intervalCheck = targetRound == 1 && !propositionFinalized
                ? intervalCheck(docId, alignedRound.aligned().propositions())
                : null;

        FreezeSummaryVO freeze = null;
        if (frozen) {
            FreezeSummaryRow row = frozenSnapshotMapper.findFreezeSummary(docId);
            if (row != null) {
                freeze = new FreezeSummaryVO(row.freezeId(), row.snapshotHash(), row.propositionCount(),
                        row.relationCount(), row.frozenAt(), row.taskStatus());
            }
        }

        return new ComparisonVO(docId, doc.getCaseNo(), targetRound, stage, adjudicable, remainingCount,
                intervalCheck, versions, itemVOs,
                new ComparisonSummaryVO(items.size(), conflictItems, propositionConflicts, relationConflicts),
                LocalDateTime.now(), freeze);
    }

    /**
     * 首轮命题定稿前的区间完整性检查：把「无分歧自动采纳 + 已落库的命题轮裁定」结算成候选最终命题集，
     * 再与已发布统一切分区间比对，每个统一切分区间必须恰好对应一条候选命题。
     */
    public IntervalCheckVO intervalCheck(long docId, List<ComparisonAligner.Item> propositionItems) {
        Map<String, DecisionRow> decisions = new HashMap<>();
        for (DecisionRow row : adjudicationMapper.listDecisions(docId, 1, "PROPOSITION")) {
            decisions.put(row.itemKey(), row);
        }
        List<ResolvedProposition> candidates = resolvePropositions(propositionItems, decisions);
        List<PublishedSegment> segments = adjudicationMapper.listPublishedSegments(docId);

        List<IntervalIssueVO> issues = new ArrayList<>();
        for (PublishedSegment segment : segments) {
            int count = 0;
            for (ResolvedProposition candidate : candidates) {
                if (candidate.charStart() == segment.charStart() && candidate.charEnd() == segment.charEnd()) {
                    count++;
                }
            }
            if (count == 0) {
                issues.add(new IntervalIssueVO(segment.charStart(), segment.charEnd(), "MISSING"));
            } else if (count > 1) {
                issues.add(new IntervalIssueVO(segment.charStart(), segment.charEnd(), "DUPLICATE"));
            }
        }
        for (ResolvedProposition candidate : candidates) {
            boolean matched = false;
            for (PublishedSegment segment : segments) {
                if (candidate.charStart() == segment.charStart() && candidate.charEnd() == segment.charEnd()) {
                    matched = true;
                    break;
                }
            }
            if (!matched) {
                issues.add(new IntervalIssueVO(candidate.charStart(), candidate.charEnd(), "UNMATCHED"));
            }
        }
        issues.sort(Comparator.comparingInt(IntervalIssueVO::charStart).thenComparingInt(IntervalIssueVO::charEnd));
        boolean complete = !segments.isEmpty() && issues.isEmpty() && candidates.size() == segments.size();
        return new IntervalCheckVO(complete, segments.size(), candidates.size(), issues);
    }

    /**
     * 由无分歧自动采纳 + 已落库的命题轮裁定结算候选最终命题（按字符区间升序）。
     */
    public List<ResolvedProposition> resolvePropositions(List<ComparisonAligner.Item> propositionItems,
                                                        Map<String, DecisionRow> decisions) {
        List<ResolvedProposition> result = new ArrayList<>();
        for (ComparisonAligner.Item item : propositionItems) {
            ResolvedProposition resolved = resolveProposition(item, decisions.get(item.itemKey()));
            if (resolved != null) {
                result.add(resolved);
            }
        }
        result.sort(Comparator.comparingInt(ResolvedProposition::charStart)
                .thenComparingInt(ResolvedProposition::charEnd)
                .thenComparing(ResolvedProposition::itemKey));
        return result;
    }

    private ResolvedProposition resolveProposition(ComparisonAligner.Item item, DecisionRow decision) {
        if (!item.conflict()) {
            ComparisonAligner.Form chosen = firstPresent(item);
            return chosen == null ? null : new ResolvedProposition(item.itemKey(), startOf(chosen), endOf(chosen),
                    chosen.text(), chosen.labelCode());
        }
        if (decision == null) {
            return null;
        }
        String kind = decision.decision() == null ? "" : decision.decision();
        if ("EXCLUDE".equals(kind)) {
            return null;
        }
        if ("SELECT_VERSION".equals(kind)) {
            long versionId;
            try {
                versionId = Long.parseLong(decision.sourceRef());
            } catch (NumberFormatException e) {
                return null;
            }
            for (ComparisonAligner.Form form : item.forms()) {
                if (form.present() && form.versionId() == versionId) {
                    return new ResolvedProposition(item.itemKey(), startOf(form), endOf(form),
                            form.text(), form.labelCode());
                }
            }
            return null;
        }
        if ("MERGE".equals(kind) || "CREATE_NEW".equals(kind)) {
            ComparisonAligner.Form chosen = firstPresent(item);
            if (chosen == null) {
                return null;
            }
            String text = decision.mergedText() != null && !decision.mergedText().isBlank()
                    ? decision.mergedText() : chosen.text();
            String label = decision.labelCode() != null && !decision.labelCode().isBlank()
                    ? decision.labelCode() : chosen.labelCode();
            return new ResolvedProposition(item.itemKey(), startOf(chosen), endOf(chosen), text, label);
        }
        return null;
    }

    private static ComparisonAligner.Form firstPresent(ComparisonAligner.Item item) {
        for (ComparisonAligner.Form form : item.forms()) {
            if (form.present()) {
                return form;
            }
        }
        return null;
    }

    private static int startOf(ComparisonAligner.Form form) {
        return form.charStart() == null ? 0 : form.charStart();
    }

    private static int endOf(ComparisonAligner.Form form) {
        return form.charEnd() == null ? 0 : form.charEnd();
    }

    /**
     * 构建某一轮的对齐结果；round=1 取命题轮提交，round=2 取关系轮提交。
     *
     * <p>不校验角色与分配，调用方负责鉴权。</p>
     */
    public AlignedRound buildRound(int round, List<SubmissionRow> allSubmissions) {
        String roundType = round == 1 ? "PROPOSITION" : "RELATION";
        List<SubmissionRow> rows = new ArrayList<>();
        List<ComparisonAligner.Input> inputs = new ArrayList<>();
        for (SubmissionRow row : allSubmissions) {
            if (!roundType.equals(row.roundType())) {
                continue;
            }
            rows.add(row);
            inputs.add(new ComparisonAligner.Input(row.submissionId(), SnapshotParser.parse(row.snapshotJson())));
        }
        return new AlignedRound(round, rows, inputs, ComparisonAligner.align(inputs));
    }

    /**
     * 缺省取该文书最新轮次；显式指定的轮次若没有有效提交则视为状态冲突。
     */
    private int resolveRound(Integer round, List<SubmissionRow> submissions) {
        boolean hasProposition = submissions.stream().anyMatch(s -> "PROPOSITION".equals(s.roundType()));
        boolean hasRelation = submissions.stream().anyMatch(s -> "RELATION".equals(s.roundType()));
        if (round == null) {
            if (hasRelation) {
                return 2;
            }
            if (hasProposition) {
                return 1;
            }
            throw new BusinessException(ErrorCode.ADJUDICATION_STATUS_INVALID, "该文书尚无有效提交快照，不可比对");
        }
        int value = round.intValue();
        if (value != 1 && value != 2) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "round 只能为 1（命题轮）或 2（关系轮）");
        }
        boolean has = value == 1 ? hasProposition : hasRelation;
        if (!has) {
            throw new BusinessException(ErrorCode.ADJUDICATION_STATUS_INVALID,
                    value == 1 ? "命题轮尚无有效提交快照" : "关系轮尚无有效提交快照");
        }
        return value;
    }
}
