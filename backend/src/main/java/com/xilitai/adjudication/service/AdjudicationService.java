package com.xilitai.adjudication.service;

import com.xilitai.adjudication.dto.AdjudicationRequests;
import com.xilitai.adjudication.dto.AdjudicationRequests.DecisionItem;
import com.xilitai.adjudication.mapper.AdjudicationMapper;
import com.xilitai.adjudication.mapper.AdjudicationMapper.DecisionRow;
import com.xilitai.adjudication.mapper.AdjudicationMapper.SubmissionRow;
import com.xilitai.adjudication.vo.AdjudicationRoundVO;
import com.xilitai.common.security.AuthUserContext;
import com.xilitai.common.security.SecurityService;
import com.xilitai.common.web.BusinessException;
import com.xilitai.common.web.ErrorCode;
import com.xilitai.task.mapper.DocumentMapper;
import com.xilitai.task.model.DocumentRecord;
import com.xilitai.task.service.AssignmentService;
import com.xilitai.task.vo.AssignmentVO;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 命题轮 / 关系轮裁定（UC-14、UC-15，设计说明书 7.4、7.5）。
 *
 * <p>裁定者逐条给出结论，结论落库且不可静默覆盖；提交前统一校验条目存在性、所选版本、
 * 关系端点存在性与是否成环。</p>
 */
@Service
public class AdjudicationService {

    private final AdjudicationMapper adjudicationMapper;
    private final DocumentMapper documentMapper;
    private final AssignmentService assignmentService;
    private final SecurityService securityService;
    private final ComparisonService comparisonService;

    public AdjudicationService(AdjudicationMapper adjudicationMapper, DocumentMapper documentMapper,
                               AssignmentService assignmentService, SecurityService securityService,
                               ComparisonService comparisonService) {
        this.adjudicationMapper = adjudicationMapper;
        this.documentMapper = documentMapper;
        this.assignmentService = assignmentService;
        this.securityService = securityService;
        this.comparisonService = comparisonService;
    }

    /** 校验通过、待落库的一条结论。 */
    private record Plan(String itemKey, String decision, String sourceRef, String mergedText,
                        String labelCode, String relationType, String subjectKey, String objectKey,
                        List<String> memberKeys, String comment) {
    }

    /**
     * 提交一轮裁定（operationId: adjudication.decide）。
     */
    @Transactional(rollbackFor = Exception.class)
    public AdjudicationRoundVO decide(AuthUserContext context, long docId, AdjudicationRequests.Decide request) {
        securityService.requireRole(context, "ADJUDICATOR");
        DocumentRecord doc = documentMapper.findById(docId);
        if (doc == null) {
            throw new BusinessException(ErrorCode.DOCUMENT_NOT_FOUND);
        }
        // 先锁文书行，再在锁内读取定稿状态：裁定写入与首轮/最终定稿共用同一把锁、同一锁序。
        AssignmentVO.AnnotationDocument annotationDoc = assignmentService.requireAnnotationDocument(
                doc.getTaskId(), docId, context.userId(), "ADJUDICATOR", true);
        if (adjudicationMapper.countFreeze(docId) > 0) {
            throw new BusinessException(ErrorCode.ADJUDICATION_STATUS_INVALID, "文书已定稿冻结，不可再裁定");
        }

        boolean proposition = request.itemType() == AdjudicationRequests.ItemType.PROPOSITION;
        TaskLabelPolicy labelPolicy = proposition ? TaskLabelPolicy.fromSnapshot(annotationDoc.labelSnapshot()) : null;
        int round = proposition ? 1 : 2;
        if (request.expectedRound() != null && request.expectedRound().intValue() != round) {
            throw new BusinessException(ErrorCode.ADJUDICATION_STATUS_INVALID, "轮次已变化，请刷新后重试");
        }
        // 该轮已定稿后，旧的裁定请求（哪怕 expectedRound 仍是这一轮）一律拒绝，不得改写已定稿的结论。
        if (adjudicationMapper.findFinalVersionId(docId, round) != null) {
            throw new BusinessException(ErrorCode.ADJUDICATION_STATUS_INVALID,
                    proposition ? "命题轮已定稿，不可再修改第一轮裁定" : "关系轮已定稿，不可再修改第二轮裁定");
        }

        List<SubmissionRow> submissions = adjudicationMapper.listSubmissions(docId);
        ComparisonService.AlignedRound alignedRound = comparisonService.buildRound(round, submissions);
        List<ComparisonAligner.Item> items = proposition
                ? alignedRound.aligned().propositions()
                : alignedRound.aligned().relations();
        if (items.isEmpty()) {
            throw new BusinessException(ErrorCode.ADJUDICATION_STATUS_INVALID,
                    proposition ? "命题轮尚无有效提交快照" : "关系轮尚无有效提交快照");
        }

        Map<String, ComparisonAligner.Item> itemByKey = new LinkedHashMap<>();
        for (ComparisonAligner.Item item : items) {
            itemByKey.put(item.itemKey(), item);
        }
        Set<String> propositionKeys = new HashSet<>();
        for (ComparisonAligner.Item item : alignedRound.aligned().propositions()) {
            propositionKeys.add(item.itemKey());
        }
        Set<String> relationKeys = new HashSet<>();
        for (ComparisonAligner.Item item : alignedRound.aligned().relations()) {
            relationKeys.add(item.itemKey());
        }

        List<Plan> plans = validate(proposition, request.decisions(), itemByKey, propositionKeys, relationKeys,
                labelPolicy);

        List<DecisionRow> existing = adjudicationMapper.listDecisions(docId, round, request.itemType().name());
        if (round == 2) {
            assertNoCycle(plans, existing, itemByKey);
        }

        LocalDateTime now = LocalDateTime.now();
        for (Plan plan : plans) {
            adjudicationMapper.upsertDecision(docId, round, request.itemType().name(), plan.itemKey(),
                    plan.decision(), plan.sourceRef(), plan.mergedText(), plan.labelCode(),
                    plan.relationType(), plan.subjectKey(), plan.objectKey(),
                    plan.memberKeys() == null ? null : RelationMembers.toJson(plan.memberKeys()),
                    plan.comment(), context.userId());
        }

        Set<String> decidedKeys = new HashSet<>();
        for (DecisionRow row : existing) {
            decidedKeys.add(row.itemKey());
        }
        for (Plan plan : plans) {
            decidedKeys.add(plan.itemKey());
        }
        Set<String> disputed = new HashSet<>();
        for (ComparisonAligner.Item item : items) {
            if (item.conflict()) {
                disputed.add(item.itemKey());
            }
        }
        int decidedCount = 0;
        int remainingCount = 0;
        for (String key : disputed) {
            if (decidedKeys.contains(key)) {
                decidedCount++;
            } else {
                remainingCount++;
            }
        }

        boolean allDecided = remainingForRound(1, submissions) == 0 && remainingForRound(2, submissions) == 0;
        return new AdjudicationRoundVO(docId, round, request.itemType().name(), decidedCount, remainingCount,
                allDecided, now);
    }

    // ------------------------------------------------------------------ 校验

    private List<Plan> validate(boolean proposition, List<DecisionItem> decisionItems,
                                Map<String, ComparisonAligner.Item> itemByKey,
                                Set<String> propositionKeys, Set<String> relationKeys,
                                TaskLabelPolicy labelPolicy) {
        List<Plan> plans = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (DecisionItem decisionItem : decisionItems) {
            String itemKey = decisionItem.itemKey();
            if (!seen.add(itemKey)) {
                throw new BusinessException(ErrorCode.ANNOTATION_SUBMISSION_INVALID,
                        "同一请求内裁定条目重复：" + itemKey);
            }
            ComparisonAligner.Item item = itemByKey.get(itemKey);
            if (item == null) {
                throw new BusinessException(ErrorCode.ANNOTATION_SUBMISSION_INVALID,
                        "裁定条目不存在于本轮比对：" + itemKey);
            }
            String decision = decisionItem.decision().name();
            String sourceRef = null;
            String mergedText = null;
            String labelCode = null;
            String relationType = null;
            String subjectKey = null;
            String objectKey = null;
            List<String> memberKeys = null;
            String comment = decisionItem.comment();

            switch (decisionItem.decision()) {
                case SELECT_VERSION -> {
                    Long sourceVersionId = decisionItem.sourceVersionId();
                    if (sourceVersionId == null) {
                        throw new BusinessException(ErrorCode.ANNOTATION_SUBMISSION_INVALID,
                                "选版本裁定需指定 sourceVersionId：" + itemKey);
                    }
                    ComparisonAligner.Form form = null;
                    for (ComparisonAligner.Form candidate : item.forms()) {
                        if (candidate.versionId() == sourceVersionId && candidate.present()) {
                            form = candidate;
                            break;
                        }
                    }
                    if (form == null) {
                        throw new BusinessException(ErrorCode.ANNOTATION_SUBMISSION_INVALID,
                                "所选版本不包含该条目：" + itemKey);
                    }
                    sourceRef = String.valueOf(sourceVersionId);
                    if (proposition) {
                        labelCode = form.labelCode();
                    } else {
                        relationType = form.relationType();
                        subjectKey = form.subjectKey();
                        objectKey = form.objectKey();
                        memberKeys = form.memberKeys();
                    }
                }
                case MERGE -> {
                    if (decisionItem.mergedText() == null || decisionItem.mergedText().isBlank()) {
                        throw new BusinessException(ErrorCode.ANNOTATION_SUBMISSION_INVALID,
                                "合并裁定需填写 mergedText：" + itemKey);
                    }
                    mergedText = decisionItem.mergedText().trim();
                    if (proposition) {
                        labelCode = blankToNull(decisionItem.labelCode());
                    } else {
                        relationType = decisionItem.relationType() == null
                                ? null : decisionItem.relationType().name();
                        subjectKey = decisionItem.subjectKey();
                        objectKey = decisionItem.objectKey();
                        memberKeys = decisionItem.memberKeys();
                    }
                }
                case CREATE_NEW -> {
                    if (proposition) {
                        labelCode = blankToNull(decisionItem.labelCode());
                        if (labelCode == null) {
                            throw new BusinessException(ErrorCode.ANNOTATION_SUBMISSION_INVALID,
                                    "新建/重标命题需填写 labelCode：" + itemKey);
                        }
                    } else {
                        relationType = decisionItem.relationType() == null
                                ? null : decisionItem.relationType().name();
                        subjectKey = decisionItem.subjectKey();
                        objectKey = decisionItem.objectKey();
                        memberKeys = decisionItem.memberKeys();
                    }
                }
                case EXCLUDE -> {
                    if (comment == null || comment.isBlank()) {
                        throw new BusinessException(ErrorCode.ANNOTATION_SUBMISSION_INVALID,
                                "剔除需填写原因（comment）：" + itemKey);
                    }
                    comment = comment.trim();
                }
                default -> throw new BusinessException(ErrorCode.ANNOTATION_SUBMISSION_INVALID,
                        "不支持的裁定结论：" + decision);
            }

            if (proposition && labelCode != null) {
                labelCode = labelPolicy.normalizeFinalLabel(labelCode);
            }
            if (!proposition && !"EXCLUDE".equals(decision)) {
                memberKeys = validateRelationDecision(itemKey, relationType, subjectKey, objectKey,
                        memberKeys, propositionKeys, relationKeys);
            }
            plans.add(new Plan(itemKey, decision, sourceRef, mergedText, labelCode, relationType,
                    subjectKey, objectKey, memberKeys, comment));
        }
        return plans;
    }

    /** 校验关系裁定形态，返回规范排序后的 I 类成员键；非 I 返回 null。 */
    private List<String> validateRelationDecision(String itemKey, String relationType, String subjectKey,
                                                  String objectKey, List<String> memberKeys,
                                                  Set<String> propositionKeys, Set<String> relationKeys) {
        if (isBlank(relationType)) {
            throw validation("关系裁定需填写 relationType：" + itemKey);
        }
        if ("I".equalsIgnoreCase(relationType)) {
            if (!isBlank(subjectKey) || !isBlank(objectKey)) {
                throw validation("I 关系不得填写 subjectKey/objectKey：" + itemKey);
            }
            if (memberKeys == null || memberKeys.size() < 2) {
                throw validation("I 关系至少需要两个不同成员：" + itemKey);
            }
            List<String> canonical = new ArrayList<>();
            Set<String> unique = new HashSet<>();
            for (String member : memberKeys) {
                if (isBlank(member)) {
                    throw validation("I 关系成员键不能为空：" + itemKey);
                }
                String trimmed = member.trim();
                if (!unique.add(trimmed)) {
                    throw validation("I 关系成员不能重复：" + itemKey);
                }
                canonical.add(trimmed);
            }
            for (String member : canonical) {
                if (!propositionKeys.contains(member) && !relationKeys.contains(member)) {
                    throw new BusinessException(ErrorCode.ANNOTATION_SUBMISSION_INVALID,
                            "关系成员不存在：" + member);
                }
            }
            return RelationMembers.canonical(canonical);
        }
        if (memberKeys != null && !memberKeys.isEmpty()) {
            throw validation("非 I 关系不得填写成员：" + itemKey);
        }
        if (isBlank(subjectKey) || isBlank(objectKey)) {
            throw validation("关系裁定需填写 relationType、subjectKey、objectKey：" + itemKey);
        }
        if (subjectKey.equals(objectKey)) {
            throw new BusinessException(ErrorCode.ANNOTATION_CYCLE, "关系不能自环：" + itemKey);
        }
        if (!propositionKeys.contains(subjectKey) && !relationKeys.contains(subjectKey)) {
            throw new BusinessException(ErrorCode.ANNOTATION_SUBMISSION_INVALID,
                    "关系起点不存在：" + subjectKey);
        }
        if (!propositionKeys.contains(objectKey) && !relationKeys.contains(objectKey)) {
            throw new BusinessException(ErrorCode.ANNOTATION_SUBMISSION_INVALID,
                    "关系终点不存在：" + objectKey);
        }
        return null;
    }

    private static BusinessException validation(String message) {
        return new BusinessException(ErrorCode.VALIDATION_ERROR, message);
    }

    // ------------------------------------------------------------------ 成环检测

    private record Edge(String type, String from, String to, List<String> members) {}

    /**
     * 按裁定后的关系图（已落库结论 + 本次结论 + 无分歧条目）检测有向环。
     */
    private void assertNoCycle(List<Plan> plans, List<DecisionRow> existing,
                               Map<String, ComparisonAligner.Item> itemByKey) {
        Map<String, Edge> effective = new HashMap<>();
        for (DecisionRow row : existing) {
            if (itemByKey.containsKey(row.itemKey()) && !"EXCLUDE".equals(row.decision())) {
                effective.put(row.itemKey(),
                        new Edge(row.relationType(), row.subjectKey(), row.objectKey(),
                                RelationMembers.fromJson(row.memberKeys())));
            }
        }
        for (Map.Entry<String, ComparisonAligner.Item> entry : itemByKey.entrySet()) {
            ComparisonAligner.Item item = entry.getValue();
            if (effective.containsKey(entry.getKey()) || item.conflict()) {
                continue;
            }
            for (ComparisonAligner.Form form : item.forms()) {
                if (form.present()) {
                    effective.put(entry.getKey(),
                            new Edge(form.relationType(), form.subjectKey(), form.objectKey(), form.memberKeys()));
                    break;
                }
            }
        }
        for (Plan plan : plans) {
            if ("EXCLUDE".equals(plan.decision())) {
                effective.remove(plan.itemKey());
            } else {
                effective.put(plan.itemKey(),
                        new Edge(plan.relationType(), plan.subjectKey(), plan.objectKey(), plan.memberKeys()));
            }
        }

        // M/I 没有论证方向，但仍可能嵌套引用其他关系。两种环必须分图检查。
        Map<String, Set<String>> directed = new HashMap<>();
        Map<String, Set<String>> dependencies = new HashMap<>();
        effective.forEach((key, edge) -> {
            if ("I".equalsIgnoreCase(edge.type())) {
                if (edge.members() != null) {
                    dependencies.put(key, new HashSet<>(edge.members()));
                }
            } else if (edge.type() != null && edge.from() != null && edge.to() != null) {
                dependencies.put(key, new HashSet<>(List.of(edge.from(), edge.to())));
                if (!"M".equalsIgnoreCase(edge.type())) {
                    directed.computeIfAbsent(edge.from(), k -> new HashSet<>()).add(edge.to());
                }
            }
        });
        checkAcyclic(directed);
        checkAcyclic(dependencies);
    }

    private static void checkAcyclic(Map<String, Set<String>> edges) {
        // 从去重后的邻接表计算入度，保证同向 S/A 平行边只增减一次。
        Map<String, Integer> indegree = new HashMap<>();
        edges.forEach((from, targets) -> {
            indegree.putIfAbsent(from, 0);
            targets.forEach(to -> indegree.merge(to, 1, Integer::sum));
        });
        Deque<String> queue = new ArrayDeque<>();
        for (Map.Entry<String, Integer> entry : indegree.entrySet()) {
            if (entry.getValue() == 0) {
                queue.add(entry.getKey());
            }
        }
        int visited = 0;
        while (!queue.isEmpty()) {
            String node = queue.poll();
            visited++;
            for (String next : edges.getOrDefault(node, Set.of())) {
                int remaining = indegree.get(next) - 1;
                indegree.put(next, remaining);
                if (remaining == 0) {
                    queue.add(next);
                }
            }
        }
        if (visited < indegree.size()) {
            throw new BusinessException(ErrorCode.ANNOTATION_CYCLE, "裁定后的关系存在环，请先处理关系冲突");
        }
    }

    // ------------------------------------------------------------------ 统计

    /**
     * 某轮尚未裁定的分歧条目数；该轮没有有效提交时返回 -1（视为未完成）。
     */
    private int remainingForRound(int round, List<SubmissionRow> submissions) {
        ComparisonService.AlignedRound alignedRound = comparisonService.buildRound(round, submissions);
        if (alignedRound.submissions().isEmpty()) {
            return -1;
        }
        List<ComparisonAligner.Item> items = round == 1
                ? alignedRound.aligned().propositions()
                : alignedRound.aligned().relations();
        String itemType = round == 1 ? "PROPOSITION" : "RELATION";
        Set<String> decidedKeys = new HashSet<>();
        for (DecisionRow row : adjudicationMapper.listDecisions(alignedRound.submissions().get(0).docId(),
                round, itemType)) {
            decidedKeys.add(row.itemKey());
        }
        int remaining = 0;
        for (ComparisonAligner.Item item : items) {
            if (item.conflict() && !decidedKeys.contains(item.itemKey())) {
                remaining++;
            }
        }
        return remaining;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
