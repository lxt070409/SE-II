package com.xilitai.teach;

import com.xilitai.common.web.BusinessException;
import com.xilitai.common.web.ErrorCode;
import com.xilitai.teach.compare.CompareResultVO;
import com.xilitai.teach.compare.CompareStrategy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 作答与比对服务（D 域，UC-21 作答练习 / UC-22 查看比对结果）。
 */
@Service
public class AnswerService {

    private final AnswerMapper answerMapper;
    private final ExerciseMapper exerciseMapper;
    private final SampleMapper sampleMapper;
    private final CompareStrategy compareStrategy;

    public AnswerService(AnswerMapper answerMapper,
                         ExerciseMapper exerciseMapper,
                         SampleMapper sampleMapper,
                         CompareStrategy compareStrategy) {
        this.answerMapper = answerMapper;
        this.exerciseMapper = exerciseMapper;
        this.sampleMapper = sampleMapper;
        this.compareStrategy = compareStrategy;
    }

    /** 保存作答草稿（不触发比对）。 */
    @Transactional
    public long saveAnswer(long studentId, long exerciseId, AnswerRequest.SubmitAnswer req) {
        validateItems(req == null ? null : req.items());
        requireExerciseAccessForStudent(exerciseId, studentId, true);
        return saveAnswerInternal(studentId, exerciseId, req);
    }

    /** 提交作答：校验可重作次数与必填完整性，触发自动比对，返回作答 ID。 */
    @Transactional
    public AnswerVO.SubmitResult submitAnswer(long studentId, long exerciseId, AnswerRequest.SubmitAnswer req) {
        validateItems(req == null ? null : req.items());
        var exercise = requireExerciseAccessForStudent(exerciseId, studentId, true);
        // 可重作次数校验
        long submitted = answerMapper.countSubmitted(exerciseId, studentId);
        if (submitted >= exercise.maxAttempts()) {
            throw new BusinessException(ErrorCode.ATTEMPTS_EXHAUSTED, "可重作次数已用尽");
        }

        long answerId = saveAnswerInternal(studentId, exerciseId, req);
        var answer = answerMapper.findAnswer(answerId);

        // 完成度计算：已标注命题数 / 标准答案命题数
        List<AnswerMapper.AnswerItemRow> items = answerMapper.listAnswerItems(answerId);
        long propCount = items.stream().filter(i -> "P".equals(i.itemType())).count();
        long ansPropCount = sampleMapper.listItems(exercise.sampleVersionId()).stream()
                .filter(i -> "P".equals(i.itemType())).count();
        BigDecimal completeness = ansPropCount == 0
                ? BigDecimal.ZERO
                : BigDecimal.valueOf(propCount * 100.0 / ansPropCount).setScale(2, java.math.RoundingMode.HALF_UP);

        answerMapper.submitAnswer(answerId, TeachStatus.ANSWER_SUBMITTED, completeness, OffsetDateTime.now());

        // 生成比对结果
        generateComparison(answerId, exercise);

        return new AnswerVO.SubmitResult(answerId, answer.attemptNo(), "SUBMITTED");
    }

    /** 查看比对结果：校验范围、已提交与反馈策略，按 N/S/F 与 1/2 时点裁剪。 */
    public AnswerVO.ComparisonDetail getComparison(long studentId, long exerciseId) {
        var exercise = requireExerciseAccessForStudent(exerciseId, studentId, false);
        // 取「已提交」的最新一轮：学生提交后再保存草稿会新建 DRAFT 轮次，
        // 若按 findLatestAnswer（不区分状态）取，会被草稿遮蔽导致比对误判为「未提交」。
        var answer = answerMapper.findLatestSubmittedAnswer(exerciseId, studentId);
        if (answer == null || !TeachStatus.ANSWER_SUBMITTED.equals(answer.status())) {
            throw new BusinessException(ErrorCode.COMPARISON_NOT_READY, "提交后可查看比对结果");
        }

        String policy = exercise.feedbackPolicy() == null ? "N1" : exercise.feedbackPolicy();
        if (policy.isEmpty()) {
            policy = "N1";
        }
        char contentLevel = policy.charAt(0);
        if (contentLevel == 'N') {
            throw new BusinessException(ErrorCode.FEEDBACK_NOT_OPEN, "该练习未开放比对结果");
        }
        if (contentLevel != 'S' && contentLevel != 'F') {
            throw new BusinessException(ErrorCode.FEEDBACK_NOT_OPEN, "该练习未开放比对结果");
        }
        char openPoint = policy.length() > 1 ? policy.charAt(1) : '1';
        if (openPoint == '2') {
            if (exercise.closeAt() == null || OffsetDateTime.now().isBefore(exercise.closeAt())) {
                throw new BusinessException(ErrorCode.FEEDBACK_NOT_OPEN, "反馈将在截止后开放");
            }
        }

        var comparison = answerMapper.findComparison(answer.answerId());
        if (comparison == null) {
            throw new BusinessException(ErrorCode.COMPARISON_NOT_READY, "比对结果尚未生成");
        }

        List<AnswerVO.ComparisonItemVO> items;
        if (contentLevel == 'S') {
            // S 仅统计：只返回汇总计数，不返回逐条比对
            items = List.of();
        } else {
            Map<String, String> explanationByKey = new HashMap<>();
            for (SampleMapper.SampleItemRow sampleItem : sampleMapper.listItems(exercise.sampleVersionId())) {
                if (sampleItem.explanation() != null && !sampleItem.explanation().isBlank()) {
                    explanationByKey.put(sampleItem.itemType() + ":" + sampleItem.seqNo(),
                            sampleItem.explanation());
                }
            }
            List<AnswerMapper.ComparisonItemRow> rows = answerMapper.listComparisonItems(comparison.comparisonId());
            items = rows.stream()
                    .map(r -> new AnswerVO.ComparisonItemVO(
                            r.itemType(), r.answerRef(), r.keyRef(), r.conclusion(), r.explanationRef(),
                            r.keyRef() == null ? null : explanationByKey.get(r.itemType() + ":" + r.keyRef())))
                    .toList();
        }

        // 记录查看行为
        answerMapper.recordView(answer.answerId(), OffsetDateTime.now());

        return new AnswerVO.ComparisonDetail(
                comparison.comparisonId(), comparison.answerId(), comparison.sampleVersionId(),
                parseCounts(comparison.propCounts()), parseCounts(comparison.relCounts()),
                items, comparison.computedAt());
    }

    // ---- 内部 ----

    private long saveAnswerInternal(long studentId, long exerciseId, AnswerRequest.SubmitAnswer req) {
        var answer = answerMapper.findLatestAnswer(exerciseId, studentId);
        long answerId;
        if (answer == null || TeachStatus.ANSWER_SUBMITTED.equals(answer.status())) {
            int attemptNo = answer == null ? 1 : answer.attemptNo() + 1;
            AnswerMapper.AnswerEntity newAnswer = new AnswerMapper.AnswerEntity();
            newAnswer.setExerciseId(exerciseId);
            newAnswer.setStudentId(studentId);
            newAnswer.setAttemptNo(attemptNo);
            newAnswer.setStatus(TeachStatus.ANSWER_DRAFT);
            newAnswer.setViewCount(0);
            answerMapper.insertAnswer(newAnswer);
            answerId = newAnswer.getAnswerId();
        } else {
            answerId = answer.answerId();
            answerMapper.deleteItemsByAnswer(answerId);
        }
        if (req != null && req.items() != null) {
            for (AnswerRequest.AnswerItem it : req.items()) {
                answerMapper.insertAnswerItem(toEntity(answerId, it));
            }
        }
        return answerId;
    }

    /** 学生作答/查看范围校验：练习存在、target 含本人；作答须 PUBLISHED，反馈允许 CLOSED。 */
    private ExerciseMapper.ExerciseRow requireExerciseAccessForStudent(long exerciseId, long studentId,
                                                                       boolean requirePublished) {
        var exercise = exerciseMapper.findExercise(exerciseId);
        if (exercise == null) {
            throw new BusinessException(ErrorCode.EXERCISE_NOT_FOUND, "练习不存在");
        }
        if (exerciseMapper.countAccessibleTargetsForStudent(exerciseId, studentId) == 0) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "该练习未发布给当前学生");
        }
        if (requirePublished) {
            if (!TeachStatus.EXERCISE_PUBLISHED.equals(exercise.status())) {
                throw new BusinessException(ErrorCode.EXERCISE_NOT_PUBLISHED, "练习未发布或已撤回");
            }
        } else {
            boolean readable = TeachStatus.EXERCISE_PUBLISHED.equals(exercise.status())
                    || TeachStatus.EXERCISE_CLOSED.equals(exercise.status());
            if (!readable) {
                throw new BusinessException(ErrorCode.EXERCISE_NOT_PUBLISHED, "练习未发布或已撤回");
            }
        }
        return exercise;
    }

    private void validateItems(List<AnswerRequest.AnswerItem> items) {
        if (items == null) {
            return;
        }
        Set<String> seen = new HashSet<>();
        for (AnswerRequest.AnswerItem item : items) {
            if (item == null || !("P".equals(item.itemType()) || "R".equals(item.itemType()))) {
                throw new BusinessException(ErrorCode.VALIDATION_ERROR, "作答条目类型须为 P 或 R");
            }
            if (item.seqNo() == null || item.seqNo() < 1) {
                throw new BusinessException(ErrorCode.VALIDATION_ERROR, "作答条目序号须为正整数");
            }
            String key = item.itemType() + ":" + item.seqNo();
            if (!seen.add(key)) {
                throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                        "同一类型作答条目序号不能重复：" + item.itemType() + " #" + item.seqNo());
            }
        }
    }

    /** 调用 CompareStrategy 生成比对结果并落库。 */
    private void generateComparison(long answerId, ExerciseMapper.ExerciseRow exercise) {
        List<AnswerMapper.AnswerItemRow> stuItems = answerMapper.listAnswerItems(answerId);
        List<SampleMapper.SampleItemRow> ansItems = sampleMapper.listItems(exercise.sampleVersionId());

        CompareStrategy.NormalizedContent student = toNormalized(stuItems);
        CompareStrategy.NormalizedContent answer = toNormalizedAnswer(ansItems);

        CompareResultVO result = compareStrategy.compare(student, answer);

        // 统计五类命题结论 + 四类关系结论
        Map<String, Long> propCounts = result.propItems().stream()
                .collect(Collectors.groupingBy(CompareResultVO.PropCompareItem::conclusion, Collectors.counting()));
        Map<String, Long> relCounts = result.relItems().stream()
                .collect(Collectors.groupingBy(CompareResultVO.RelCompareItem::conclusion, Collectors.counting()));

        var comparison = new AnswerMapper.ComparisonEntity();
        comparison.setAnswerId(answerId);
        comparison.setSampleVersionId(exercise.sampleVersionId());
        comparison.setPropCounts(toJson(propCounts));
        comparison.setRelCounts(toJson(relCounts));
        comparison.setComputedAt(OffsetDateTime.now());
        answerMapper.insertComparison(comparison);

        for (CompareResultVO.PropCompareItem pi : result.propItems()) {
            AnswerMapper.ComparisonItemEntity item = new AnswerMapper.ComparisonItemEntity();
            item.setComparisonId(comparison.getComparisonId());
            item.setItemType("P");
            item.setAnswerRef(pi.answerRef());
            item.setKeyRef(pi.keyRef());
            item.setConclusion(pi.conclusion());
            item.setExplanationRef(pi.explanationRef());
            answerMapper.insertComparisonItem(item);
        }
        for (CompareResultVO.RelCompareItem ri : result.relItems()) {
            AnswerMapper.ComparisonItemEntity item = new AnswerMapper.ComparisonItemEntity();
            item.setComparisonId(comparison.getComparisonId());
            item.setItemType("R");
            item.setAnswerRef(ri.answerRef());
            item.setKeyRef(ri.keyRef());
            item.setConclusion(ri.conclusion());
            answerMapper.insertComparisonItem(item);
        }
    }

    private CompareStrategy.NormalizedContent toNormalized(List<AnswerMapper.AnswerItemRow> items) {
        List<CompareStrategy.NormProposition> props = new ArrayList<>();
        List<CompareStrategy.NormRelation> rels = new ArrayList<>();
        for (AnswerMapper.AnswerItemRow it : items) {
            if ("P".equals(it.itemType())) {
                props.add(new CompareStrategy.NormProposition(
                        it.seqNo(),
                        it.charStart() == null ? 0 : it.charStart(),
                        it.charEnd() == null ? 0 : it.charEnd(),
                        it.labelL1(), it.labelL2()));
            } else {
                rels.add(new CompareStrategy.NormRelation(it.seqNo(), it.relType(), it.fromSeq(), it.toSeq()));
            }
        }
        return new CompareStrategy.NormalizedContent(props, rels);
    }

    private CompareStrategy.NormalizedContent toNormalizedAnswer(List<SampleMapper.SampleItemRow> items) {
        List<CompareStrategy.NormProposition> props = new ArrayList<>();
        List<CompareStrategy.NormRelation> rels = new ArrayList<>();
        for (SampleMapper.SampleItemRow it : items) {
            if ("P".equals(it.itemType())) {
                props.add(new CompareStrategy.NormProposition(
                        it.seqNo(),
                        it.charStart() == null ? 0 : it.charStart(),
                        it.charEnd() == null ? 0 : it.charEnd(),
                        it.labelL1(), it.labelL2()));
            } else {
                rels.add(new CompareStrategy.NormRelation(it.seqNo(), it.relType(), it.fromSeq(), it.toSeq()));
            }
        }
        return new CompareStrategy.NormalizedContent(props, rels);
    }

    private String toJson(Map<String, Long> counts) {
        StringBuilder sb = new StringBuilder("{");
        counts.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(e ->
                sb.append('"').append(e.getKey()).append("\":").append(e.getValue()).append(','));
        if (sb.charAt(sb.length() - 1) == ',') {
            sb.setLength(sb.length() - 1);
        }
        return sb.append('}').toString();
    }

    private List<AnswerVO.CountEntry> parseCounts(String json) {
        List<AnswerVO.CountEntry> entries = new ArrayList<>();
        if (json == null || json.isBlank()) {
            return entries;
        }
        // 简单解析 {"OK":2,"MI":1,...}
        String inner = json.trim();
        if (inner.startsWith("{") && inner.endsWith("}")) {
            inner = inner.substring(1, inner.length() - 1);
        }
        if (inner.isBlank()) {
            return entries;
        }
        for (String pair : inner.split(",")) {
            String[] kv = pair.split(":");
            if (kv.length == 2) {
                String code = kv[0].trim().replace("\"", "");
                int count = Integer.parseInt(kv[1].trim());
                entries.add(new AnswerVO.CountEntry(code, count));
            }
        }
        return entries;
    }

    private AnswerMapper.AnswerItemEntity toEntity(long answerId, AnswerRequest.AnswerItem it) {
        AnswerMapper.AnswerItemEntity e = new AnswerMapper.AnswerItemEntity();
        e.setAnswerId(answerId);
        e.setItemType(it.itemType());
        e.setSeqNo(it.seqNo());
        e.setCharStart(it.charStart());
        e.setCharEnd(it.charEnd());
        e.setLabelL1(it.labelL1());
        e.setLabelL2(it.labelL2());
        e.setRelType(it.relType());
        e.setFromSeq(it.fromSeq());
        e.setToSeq(it.toSeq());
        return e;
    }
}
