package com.xilitai.adjudication.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xilitai.adjudication.dto.FreezeRequest;
import com.xilitai.adjudication.mapper.AdjudicationMapper;
import com.xilitai.adjudication.mapper.AdjudicationMapper.DecisionRow;
import com.xilitai.adjudication.mapper.AdjudicationMapper.PublishedSegment;
import com.xilitai.adjudication.mapper.AdjudicationMapper.SubmissionRow;
import com.xilitai.adjudication.vo.FreezeVO;
import com.xilitai.adjudication.vo.IntervalCheckVO;
import com.xilitai.adjudication.vo.PropositionFreezeVO;
import com.xilitai.annotation.service.AnnotationRoundService;
import com.xilitai.common.security.AuthUserContext;
import com.xilitai.common.security.SecurityService;
import com.xilitai.common.web.BusinessException;
import com.xilitai.common.web.ErrorCode;
import com.xilitai.task.mapper.TaskMapper;
import com.xilitai.task.model.Task;
import com.xilitai.task.service.AssignmentService;
import com.xilitai.task.service.TaskService;
import com.xilitai.task.vo.AssignmentVO;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 定稿冻结（UC-16，设计说明书 7.6）。
 *
 * <p>首轮命题定稿后由裁定者显式确认，写出第一轮定稿命题集并入关系轮；
 * 第二轮定稿后由裁定者再次确认，写出最终冻结快照并不可再改。
 * 两个动作与 {@link AdjudicationService#decide} 共用同一把文书行锁和同一把锁序，
 * 锁内读取的定稿状态才可信。</p>
 */
@Service
public class FreezeService {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Set<String> DIRECTED_RELATION_TYPES = Set.of("S", "A", "J");

    private final AdjudicationMapper adjudicationMapper;
    private final AssignmentService assignmentService;
    private final SecurityService securityService;
    private final ComparisonService comparisonService;
    private final AnnotationRoundService annotationRoundService;
    private final TaskMapper taskMapper;
    private final TaskService taskService;

    public FreezeService(AdjudicationMapper adjudicationMapper, AssignmentService assignmentService,
                         SecurityService securityService, ComparisonService comparisonService,
                         AnnotationRoundService annotationRoundService, TaskMapper taskMapper,
                         TaskService taskService) {
        this.adjudicationMapper = adjudicationMapper;
        this.assignmentService = assignmentService;
        this.securityService = securityService;
        this.comparisonService = comparisonService;
        this.annotationRoundService = annotationRoundService;
        this.taskMapper = taskMapper;
        this.taskService = taskService;
    }

    /** 一条待落库的定稿关系。 */
    private record FinalRelation(String itemKey, String relType, String fromRef, String toRef,
                                 String formalExpr, boolean nested, boolean locked) {
    }

    /** 一条待结算的关系（来源：无分歧的第一版，或审判者已落库的裁定）。 */
    private record RelationDraft(String itemKey, String relType, String subject, String object,
                                 List<String> members, boolean excluded) {
        boolean identity() {
            return "I".equalsIgnoreCase(relType);
        }
    }

    /**
     * 首轮命题定稿：把「无分歧自动采纳 + 已落库命题轮裁定」结算为最终命题集、校验区间完整后落库，
     * 并开启关系轮（调用 B 的 {@link AnnotationRoundService#openRelations}）。
     */
    @Transactional(rollbackFor = Exception.class)
    public PropositionFreezeVO freezePropositions(AuthUserContext context, long docId) {
        securityService.requireRole(context, "ADJUDICATOR");
        AssignmentVO.AnnotationDocument doc = assignmentService.requireAnnotationDocument(
                null, docId, context.userId(), "ADJUDICATOR", true);
        if (adjudicationMapper.countFreeze(docId) > 0) {
            throw invalid("文书已定稿冻结，不可再裁定");
        }
        if (adjudicationMapper.findFinalVersionId(docId, 1) != null) {
            throw invalid("命题轮已定稿，请勿重复提交");
        }
        if (doc.guideVersion() == null || doc.guideVersion().isBlank()) {
            throw invalid("指南版本为空，不可定稿");
        }
        TaskLabelPolicy labelPolicy = TaskLabelPolicy.fromSnapshot(doc.labelSnapshot());

        List<SubmissionRow> submissions = adjudicationMapper.listSubmissions(docId);
        ComparisonService.AlignedRound round = comparisonService.buildRound(1, submissions);
        if (round.submissions().isEmpty()) {
            throw invalid("命题轮尚无有效提交快照");
        }
        List<ComparisonAligner.Item> items = round.aligned().propositions();
        Map<String, DecisionRow> decisions = decisionMap(
                adjudicationMapper.listDecisions(docId, 1, "PROPOSITION"));
        int remaining = remainingConflicts(items, decisions);
        if (remaining > 0) {
            throw invalid("命题轮尚有 " + remaining + " 条分歧未裁定，不能定稿");
        }
        if (items.isEmpty()) {
            throw invalid("命题轮尚无有效命题可比对");
        }

        IntervalCheckVO intervalCheck = comparisonService.intervalCheck(docId, items);
        if (!intervalCheck.complete()) {
            throw invalid("命题区间与统一切分尚不一致，请先处理缺失或重复的区间");
        }

        List<ComparisonService.ResolvedProposition> finals = comparisonService.resolvePropositions(items, decisions);
        List<PublishedSegment> segments = adjudicationMapper.listPublishedSegments(docId);
        Map<String, Long> segmentIdByRange = new HashMap<>();
        for (PublishedSegment segment : segments) {
            segmentIdByRange.put(rangeKey(segment.charStart(), segment.charEnd()), segment.segmentId());
        }

        Map<String, Object> versionParam = new LinkedHashMap<>();
        versionParam.put("docId", docId);
        versionParam.put("round", 1);
        versionParam.put("guideVersion", doc.guideVersion());
        versionParam.put("frozenBy", context.userId());
        adjudicationMapper.insertPropSetVersion(versionParam);
        long versionId = ((Number) versionParam.get("propSetVersionId")).longValue();

        int seq = 0;
        for (ComparisonService.ResolvedProposition proposition : finals) {
            seq++;
            String[] label = labelPolicy.resolveFinalLabel(proposition.labelCode());
            Long segmentId = segmentIdByRange.get(rangeKey(proposition.charStart(), proposition.charEnd()));
            adjudicationMapper.insertFinalProposition(versionId, segmentId, seq,
                    proposition.charStart(), proposition.charEnd(), label[0], label[1],
                    sha256Hex(proposition.text()), null);
        }

        annotationRoundService.openRelations(context, docId, versionId);

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("docId", docId);
        detail.put("propSetVersionId", versionId);
        detail.put("propositionCount", seq);
        adjudicationMapper.insertAudit(context.userId(), "PROPOSITION_FREEZE", "PROP_SET_VERSION",
                String.valueOf(versionId), json(detail));

        return new PropositionFreezeVO(docId, versionId, seq, LocalDateTime.now());
    }

    /**
     * 最终定稿冻结（operationId: adjudication.freeze）：校验关系轮已全部裁定后，
     * 写第二轮关系集与冻结快照，并把文书置为不可再改。
     */
    @Transactional(rollbackFor = Exception.class)
    public FreezeVO freeze(AuthUserContext context, long docId, FreezeRequest request) {
        securityService.requireRole(context, "ADJUDICATOR");
        AssignmentVO.AnnotationDocument doc = assignmentService.requireAnnotationDocument(
                null, docId, context.userId(), "ADJUDICATOR", true);
        if (adjudicationMapper.countFreeze(docId) > 0) {
            throw invalid("文书已定稿冻结，不可再次冻结");
        }
        Long round1Version = adjudicationMapper.findFinalVersionId(docId, 1);
        if (round1Version == null) {
            throw invalid("命题轮尚未定稿，不可冻结");
        }
        if (adjudicationMapper.findFinalVersionId(docId, 2) != null) {
            throw invalid("关系轮已定稿，请勿重复冻结");
        }
        if (doc.guideVersion() == null || doc.guideVersion().isBlank()) {
            throw invalid("指南版本为空，不可定稿");
        }
        TaskLabelPolicy labelPolicy = TaskLabelPolicy.fromSnapshot(doc.labelSnapshot());

        List<SubmissionRow> submissions = adjudicationMapper.listSubmissions(docId);
        ComparisonService.AlignedRound relationRound = comparisonService.buildRound(2, submissions);
        if (relationRound.submissions().isEmpty()) {
            throw invalid("关系轮尚无有效提交快照");
        }
        requireAllAnnotatorsSubmitted(doc.taskId(), docId, relationRound.submissions());
        List<ComparisonAligner.Item> relationItems = relationRound.aligned().relations();
        Map<String, DecisionRow> relationDecisions = decisionMap(
                adjudicationMapper.listDecisions(docId, 2, "RELATION"));
        int remaining = remainingConflicts(relationItems, relationDecisions);
        if (remaining > 0) {
            throw invalid("关系轮尚有 " + remaining + " 条分歧未裁定，不能冻结");
        }

        List<ComparisonAligner.Item> round1Items = comparisonService.buildRound(1, submissions).aligned().propositions();
        Map<String, DecisionRow> round1Decisions = decisionMap(
                adjudicationMapper.listDecisions(docId, 1, "PROPOSITION"));
        List<ComparisonService.ResolvedProposition> finals =
                comparisonService.resolvePropositions(round1Items, round1Decisions);
        for (ComparisonService.ResolvedProposition proposition : finals) {
            labelPolicy.resolveFinalLabel(proposition.labelCode());
        }

        Map<String, Integer> seqByToken = tokenSeq(relationRound.aligned().propositions());

        List<RelationDraft> drafts = relationDrafts(relationItems, relationDecisions);
        Map<String, String> exprByItem = resolveRelationExpressions(drafts, seqByToken);
        List<FinalRelation> finalRelations = finalRelations(drafts, seqByToken, exprByItem);

        Map<String, Object> round2Param = new LinkedHashMap<>();
        round2Param.put("docId", docId);
        round2Param.put("round", 2);
        round2Param.put("guideVersion", doc.guideVersion());
        round2Param.put("frozenBy", context.userId());
        adjudicationMapper.insertPropSetVersion(round2Param);
        long round2Version = ((Number) round2Param.get("propSetVersionId")).longValue();

        for (FinalRelation relation : finalRelations) {
            adjudicationMapper.insertFinalRelation(round2Version, relation.relType(), relation.fromRef(),
                    relation.toRef(), relation.formalExpr(), relation.nested(), relation.locked());
        }

        String payloadJson = json(payload(docId, doc.guideVersion(), finals, finalRelations));
        String snapshotHash = sha256Hex(payloadJson);

        Map<String, Object> freezeParam = new LinkedHashMap<>();
        freezeParam.put("docId", docId);
        freezeParam.put("propVersionRef", "1:" + round1Version + ",2:" + round2Version);
        freezeParam.put("payloadHash", snapshotHash);
        freezeParam.put("guideVersion", doc.guideVersion());
        freezeParam.put("payload", payloadJson);
        freezeParam.put("frozenBy", context.userId());
        adjudicationMapper.insertFreezeSnapshot(freezeParam);
        long freezeId = ((Number) freezeParam.get("freezeId")).longValue();

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("docId", docId);
        detail.put("freezeId", freezeId);
        detail.put("snapshotHash", snapshotHash);
        detail.put("propositionCount", finals.size());
        detail.put("relationCount", finalRelations.size());
        detail.put("createStandardAnswer", request != null && Boolean.TRUE.equals(request.createStandardAnswer()));
        if (request != null && request.comment() != null) {
            detail.put("comment", request.comment());
        }
        adjudicationMapper.insertAudit(context.userId(), "ADJUDICATION_FREEZE", "FREEZE_SNAPSHOT",
                String.valueOf(freezeId), json(detail));

        taskService.syncFrozenStatusByDocument(docId);
        Task task = taskMapper.findById(doc.taskId());
        String taskStatus = task == null ? null : task.getStatus();
        return new FreezeVO(freezeId, docId, 2, snapshotHash, finals.size(), finalRelations.size(),
                LocalDateTime.now(), taskStatus);
    }

    /** 关系轮冻结前要求该文书全部生效分配标注员均已提交关系轮快照。 */
    private void requireAllAnnotatorsSubmitted(long taskId, long docId, List<SubmissionRow> submissions) {
        Set<String> submitted = new HashSet<>();
        for (SubmissionRow row : submissions) {
            if ("RELATION".equalsIgnoreCase(row.roundType())) {
                submitted.add(String.valueOf(row.annotatorId()));
            }
        }
        List<String> missing = new ArrayList<>();
        for (AssignmentVO.Annotator annotator : assignmentService.listAnnotatorsForShare(taskId, docId)) {
            if (!submitted.contains(String.valueOf(annotator.assigneeId()))) {
                String name = annotator.assigneeName() == null || annotator.assigneeName().isBlank()
                        ? String.valueOf(annotator.assigneeId())
                        : annotator.assigneeName() + "(" + annotator.assigneeId() + ")";
                missing.add(name);
            }
        }
        if (!missing.isEmpty()) {
            throw invalid("关系轮尚有标注员未提交，不能冻结：" + String.join("、", missing));
        }
    }

    // ------------------------------------------------------------------ 关系结算

    private static List<RelationDraft> relationDrafts(List<ComparisonAligner.Item> relationItems,
                                                      Map<String, DecisionRow> decisions) {
        List<RelationDraft> drafts = new ArrayList<>();
        for (ComparisonAligner.Item item : relationItems) {
            DecisionRow decision = decisions.get(item.itemKey());
            if (!item.conflict()) {
                ComparisonAligner.Form form = firstPresent(item);
                if (form != null) {
                    drafts.add(new RelationDraft(item.itemKey(), form.relationType(), form.subjectKey(),
                            form.objectKey(), form.memberKeys() == null ? null : List.copyOf(form.memberKeys()),
                            false));
                }
                continue;
            }
            if (decision == null) {
                continue;
            }
            if ("EXCLUDE".equals(decision.decision())) {
                drafts.add(new RelationDraft(item.itemKey(), null, null, null, null, true));
                continue;
            }
            drafts.add(new RelationDraft(item.itemKey(), decision.relationType(), decision.subjectKey(),
                    decision.objectKey(), RelationMembers.fromJson(decision.memberKeys()), false));
        }
        return drafts;
    }

    /**
     * 把关系端点里的条目键（命题 P1 或关系 R1）解析为定稿序号/嵌套表达式；
     * 嵌套关系可能晚于引用它的关系解析成功，所以反复迭代到不再有新进展。
     */
    private static Map<String, String> resolveRelationExpressions(List<RelationDraft> drafts,
                                                                  Map<String, Integer> seqByToken) {
        Map<String, String> exprByItem = new HashMap<>();
        boolean progress = true;
        while (progress) {
            progress = false;
            for (RelationDraft draft : drafts) {
                if (draft.excluded() || exprByItem.containsKey(draft.itemKey())) {
                    continue;
                }
                String expr = relationExpr(draft, seqByToken, exprByItem);
                if (expr != null) {
                    exprByItem.put(draft.itemKey(), expr);
                    progress = true;
                }
            }
        }
        for (RelationDraft draft : drafts) {
            if (!draft.excluded() && !exprByItem.containsKey(draft.itemKey())) {
                throw invalid("关系端点无法解析为定稿命题：" + draft.itemKey());
            }
        }
        return exprByItem;
    }

    private static String relationExpr(RelationDraft draft, Map<String, Integer> seqByToken,
                                       Map<String, String> exprByItem) {
        if (draft.identity()) {
            List<String> parts = new ArrayList<>();
            List<String> members = draft.members() == null ? List.of() : draft.members();
            for (String member : members) {
                String part = resolveToken(member, seqByToken, exprByItem);
                if (part == null) {
                    return null;
                }
                parts.add(part);
            }
            if (parts.size() < 2) {
                throw invalid("同一关系至少需要两个成员：" + draft.itemKey());
            }
            return "I(" + String.join(",", parts) + ")";
        }
        String from = resolveToken(draft.subject(), seqByToken, exprByItem);
        String to = resolveToken(draft.object(), seqByToken, exprByItem);
        if (from == null || to == null) {
            return null;
        }
        return draft.relType() + "(" + from + "," + to + ")";
    }

    private static List<FinalRelation> finalRelations(List<RelationDraft> drafts, Map<String, Integer> seqByToken,
                                                      Map<String, String> exprByItem) {
        List<FinalRelation> finals = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (RelationDraft draft : drafts) {
            if (draft.excluded()) {
                continue;
            }
            String formalExpr = exprByItem.get(draft.itemKey());
            if (formalExpr == null || formalExpr.isBlank()) {
                continue;
            }
            String fromRef;
            String toRef;
            boolean nested;
            if (draft.identity()) {
                List<String> parts = new ArrayList<>();
                List<String> members = draft.members() == null ? List.of() : draft.members();
                if (members.size() < 2) {
                    throw invalid("同一关系至少需要两个成员：" + draft.itemKey());
                }
                for (String member : members) {
                    String part = resolveToken(member, seqByToken, exprByItem);
                    if (part == null) {
                        throw invalid("关系端点无法解析为定稿命题：" + draft.itemKey());
                    }
                    parts.add(part);
                }
                String joined = String.join(",", parts);
                fromRef = "{" + joined + "}";
                toRef = fromRef;
                nested = parts.stream().anyMatch(p -> p.indexOf('(') >= 0);
            } else {
                fromRef = resolveToken(draft.subject(), seqByToken, exprByItem);
                toRef = resolveToken(draft.object(), seqByToken, exprByItem);
                if (fromRef == null || toRef == null) {
                    throw invalid("关系端点无法解析为定稿命题：" + draft.itemKey());
                }
                nested = fromRef.indexOf('(') >= 0 || toRef.indexOf('(') >= 0;
            }
            if (fromRef.length() > 32 || toRef.length() > 32 || formalExpr.length() > 64) {
                throw invalid("关系表达式过长，无法冻结：" + draft.itemKey());
            }
            if (!seen.add(draft.relType() + "|" + fromRef + "|" + toRef)) {
                throw invalid("裁定后的关系存在重复：" + draft.itemKey());
            }
            finals.add(new FinalRelation(draft.itemKey(), draft.relType(), fromRef, toRef, formalExpr,
                    nested, DIRECTED_RELATION_TYPES.contains(draft.relType())));
        }
        return finals;
    }

    private static String resolveToken(String token, Map<String, Integer> seqByToken, Map<String, String> exprByItem) {
        if (token == null || token.isBlank()) {
            return null;
        }
        String trimmed = token.trim();
        Integer seq = seqByToken.get(trimmed);
        if (seq != null) {
            return String.valueOf(seq);
        }
        return exprByItem.get(trimmed);
    }

    /** 关系轮提交里的命题条目键 -> 定稿序号（按 char_start 升序重新编号 1..n）。 */
    private static Map<String, Integer> tokenSeq(List<ComparisonAligner.Item> propositionItems) {
        List<ComparisonAligner.Item> sorted = new ArrayList<>(propositionItems);
        sorted.sort((a, b) -> Integer.compare(startOf(a), startOf(b)));
        Map<String, Integer> seqByToken = new LinkedHashMap<>();
        int seq = 0;
        for (ComparisonAligner.Item item : sorted) {
            ComparisonAligner.Form form = firstPresent(item);
            if (form == null || form.charStart() == null) {
                throw invalid("关系轮命题缺少区间信息，无法冻结");
            }
            seqByToken.put(item.itemKey(), ++seq);
        }
        return seqByToken;
    }

    private static int startOf(ComparisonAligner.Item item) {
        ComparisonAligner.Form form = firstPresent(item);
        return form == null || form.charStart() == null ? 0 : form.charStart();
    }

    // ------------------------------------------------------------------ 快照

    private static Map<String, Object> payload(long docId, String guideVersion,
                                               List<ComparisonService.ResolvedProposition> propositions,
                                               List<FinalRelation> relations) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("schemaVersion", 1);
        payload.put("docId", docId);
        payload.put("guideVersion", guideVersion);
        List<Map<String, Object>> propNodes = new ArrayList<>();
        for (int i = 0; i < propositions.size(); i++) {
            ComparisonService.ResolvedProposition proposition = propositions.get(i);
            Map<String, Object> node = new LinkedHashMap<>();
            node.put("seqNo", i + 1);
            node.put("itemKey", proposition.itemKey());
            node.put("charStart", proposition.charStart());
            node.put("charEnd", proposition.charEnd());
            node.put("text", proposition.text());
            node.put("labelCode", proposition.labelCode());
            propNodes.add(node);
        }
        payload.put("propositions", propNodes);
        List<Map<String, Object>> relNodes = new ArrayList<>();
        int seq = 0;
        for (FinalRelation relation : relations) {
            Map<String, Object> node = new LinkedHashMap<>();
            node.put("seqNo", ++seq);
            node.put("itemKey", relation.itemKey());
            node.put("relType", relation.relType());
            node.put("fromRef", relation.fromRef());
            node.put("toRef", relation.toRef());
            node.put("formalExpr", relation.formalExpr());
            node.put("isNested", relation.nested());
            node.put("directionLocked", relation.locked());
            relNodes.add(node);
        }
        payload.put("relations", relNodes);
        return payload;
    }

    // ------------------------------------------------------------------ 工具

    private static Map<String, DecisionRow> decisionMap(List<DecisionRow> rows) {
        Map<String, DecisionRow> map = new HashMap<>();
        for (DecisionRow row : rows) {
            map.put(row.itemKey(), row);
        }
        return map;
    }

    private static int remainingConflicts(List<ComparisonAligner.Item> items, Map<String, DecisionRow> decisions) {
        int remaining = 0;
        for (ComparisonAligner.Item item : items) {
            if (item.conflict() && !decisions.containsKey(item.itemKey())) {
                remaining++;
            }
        }
        return remaining;
    }

    private static ComparisonAligner.Form firstPresent(ComparisonAligner.Item item) {
        for (ComparisonAligner.Form form : item.forms()) {
            if (form.present()) {
                return form;
            }
        }
        return null;
    }

    private static String rangeKey(int charStart, int charEnd) {
        return charStart + ":" + charEnd;
    }

    private static String json(Object value) {
        try {
            return JSON.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("冻结快照序列化失败", e);
        }
    }

    private static String sha256Hex(String text) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest((text == null ? "" : text).getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                hex.append(Character.forDigit((b >> 4) & 0xf, 16));
                hex.append(Character.forDigit(b & 0xf, 16));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }

    private static BusinessException invalid(String message) {
        return new BusinessException(ErrorCode.ADJUDICATION_STATUS_INVALID, message);
    }
}
