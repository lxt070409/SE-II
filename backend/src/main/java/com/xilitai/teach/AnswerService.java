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
import java.util.List;
import java.util.Map;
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
        var exercise = requirePublished(exerciseId);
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
        if (req.items() != null) {
            for (AnswerRequest.AnswerItem it : req.items()) {
                answerMapper.insertAnswerItem(toEntity(answerId, it));
            }
        }
        return answerId;
    }

    /** 提交作答：校验可重作次数与必填完整性，触发自动比对，返回作答 ID。 */
    @Transactional
    public AnswerVO.SubmitResult submitAnswer(long studentId, long exerciseId, AnswerRequest.SubmitAnswer req) {
        var exercise = requirePublished(exerciseId);
        // 可重作次数校验
        long submitted = answerMapper.countSubmitted(exerciseId, studentId);
        if (submitted >= exercise.maxAttempts()) {
            throw new BusinessException(ErrorCode.ATTEMPTS_EXHAUSTED, "可重作次数已用尽");
        }

        long answerId = saveAnswer(studentId, exerciseId, req);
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

    /** 查看比对结果：校验已提交与反馈策略，返回逐条结论。 */
    public AnswerVO.ComparisonDetail getComparison(long studentId, long exerciseId) {
        var answer = answerMapper.findLatestAnswer(exerciseId, studentId);
        if (answer == null || !TeachStatus.ANSWER_SUBMITTED.equals(answer.status())) {
            throw new BusinessException(ErrorCode.COMPARISON_NOT_READY, "提交后可查看比对结果");
        }
        var exercise = exerciseMapper.findExercise(exerciseId);
        if (exercise == null) {
            throw new BusinessException(ErrorCode.EXERCISE_NOT_FOUND, "练习不存在");
        }
        // 反馈策略校验：N* 不开放；S* 仅统计；F* 完整（此处后端返回完整数据，前端按策略裁剪）
        if (exercise.feedbackPolicy().startsWith("N")) {
            throw new BusinessException(ErrorCode.FEEDBACK_NOT_OPEN, "该练习未开放比对结果");
        }

        var comparison = answerMapper.findComparison(answer.answerId());
        if (comparison == null) {
            throw new BusinessException(ErrorCode.COMPARISON_NOT_READY, "比对结果尚未生成");
        }

        List<AnswerMapper.ComparisonItemRow> rows = answerMapper.listComparisonItems(comparison.comparisonId());
        List<AnswerVO.ComparisonItemVO> items = rows.stream()
                .map(r -> new AnswerVO.ComparisonItemVO(
                        r.itemType(), r.answerRef(), r.keyRef(), r.conclusion(), r.explanationRef()))
                .toList();

        // 记录查看行为
        answerMapper.recordView(answer.answerId(), OffsetDateTime.now());

        return new AnswerVO.ComparisonDetail(
                comparison.comparisonId(), comparison.answerId(), comparison.sampleVersionId(),
                parseCounts(comparison.propCounts()), parseCounts(comparison.relCounts()),
                items, comparison.computedAt());
    }

    // ---- 内部 ----

    private ExerciseMapper.ExerciseRow requirePublished(long exerciseId) {
        var exercise = exerciseMapper.findExercise(exerciseId);
        if (exercise == null) {
            throw new BusinessException(ErrorCode.EXERCISE_NOT_FOUND, "练习不存在");
        }
        if (!TeachStatus.EXERCISE_PUBLISHED.equals(exercise.status())) {
            throw new BusinessException(ErrorCode.EXERCISE_NOT_PUBLISHED, "练习未发布");
        }
        return exercise;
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
