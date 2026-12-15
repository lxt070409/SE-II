package com.xilitai.teach;

import com.xilitai.classes.mapper.ClassMapper;
import com.xilitai.common.web.BusinessException;
import com.xilitai.common.web.ErrorCode;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

/**
 * 班级学情服务（D 域，UC-23 查看班级学情）。
 *
 * <p>教师查看本人负责班级的练习完成情况、平均完整度与薄弱点；数据源只限教学侧作答与比对结果。
 * 样本不足（实际提交人数 &lt; 应作人数 / 3）时不生成薄弱点排序。</p>
 */
@Service
public class StatService {

    private static final Map<String, Integer> DIMENSION_ORDER = Map.of("L1", 0, "L2", 1, "REL_TYPE", 2);

    private final StatMapper statMapper;
    private final ClassMapper classMapper;
    private final ExerciseMapper exerciseMapper;
    private final SampleMapper sampleMapper;

    public StatService(StatMapper statMapper,
                       ClassMapper classMapper,
                       ExerciseMapper exerciseMapper,
                       SampleMapper sampleMapper) {
        this.statMapper = statMapper;
        this.classMapper = classMapper;
        this.exerciseMapper = exerciseMapper;
        this.sampleMapper = sampleMapper;
    }

    /** 汇总班级学情。 */
    public StatVO.ClassStats getClassStats(long classId, long exerciseId, long teacherId) {
        var classInfo = classMapper.findById(classId);
        if (classInfo == null) {
            throw new BusinessException(ErrorCode.CLASS_NOT_FOUND, "班级不存在");
        }
        if (!Objects.equals(classInfo.getTeacherId(), teacherId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "只能查看本人任课班级的学情");
        }
        var exercise = exerciseMapper.findExercise(exerciseId);
        if (exercise == null) {
            throw new BusinessException(ErrorCode.EXERCISE_NOT_FOUND, "练习不存在");
        }

        List<Long> expectedIds = statMapper.listExpectedStudentIds(classId);
        long expected = expectedIds.size();

        Map<Long, StatMapper.SubmittedAnswerRow> submittedByStudent = new LinkedHashMap<>();
        for (StatMapper.SubmittedAnswerRow row : statMapper.listLatestSubmittedAnswers(exerciseId, classId)) {
            submittedByStudent.put(row.studentId(), row);
        }
        List<StatMapper.SubmittedAnswerRow> submittedRows = new ArrayList<>(submittedByStudent.values());
        long submitted = submittedRows.size();

        Set<Long> submittedIds = submittedByStudent.keySet();
        List<Long> unsubmitted = expectedIds.stream()
                .filter(id -> !submittedIds.contains(id))
                .toList();

        BigDecimal completenessSum = BigDecimal.ZERO;
        for (StatMapper.SubmittedAnswerRow row : submittedRows) {
            if (row.completeness() != null) {
                completenessSum = completenessSum.add(row.completeness());
            }
        }
        BigDecimal averageCompleteness = submitted == 0
                ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
                : completenessSum.divide(BigDecimal.valueOf(submitted), 2, RoundingMode.HALF_UP);

        boolean sampleInsufficient = expected == 0 || submitted * 3L < expected;

        List<Long> answerIds = submittedRows.stream()
                .map(StatMapper.SubmittedAnswerRow::answerId)
                .toList();
        List<StatMapper.ComparisonDetailRow> details = answerIds.isEmpty()
                ? List.of()
                : statMapper.listComparisonDetails(answerIds);

        List<StatVO.ConclusionCount> conclusionCounts = countConclusions(details);
        List<StatVO.WeakPoint> weakPoints = sampleInsufficient
                ? List.of()
                : computeWeakPoints(details, exercise, submitted);

        return new StatVO.ClassStats(
                classId, exerciseId, expected, submitted, unsubmitted,
                averageCompleteness, sampleInsufficient, conclusionCounts, weakPoints);
    }

    private List<StatVO.ConclusionCount> countConclusions(List<StatMapper.ComparisonDetailRow> details) {
        Map<String, Long> counts = new TreeMap<>();
        for (StatMapper.ComparisonDetailRow row : details) {
            if (row.conclusion() != null) {
                counts.merge(row.conclusion(), 1L, Long::sum);
            }
        }
        return counts.entrySet().stream()
                .map(e -> new StatVO.ConclusionCount(e.getKey(), e.getValue()))
                .toList();
    }

    private List<StatVO.WeakPoint> computeWeakPoints(List<StatMapper.ComparisonDetailRow> details,
                                                     ExerciseMapper.ExerciseRow exercise,
                                                     long submitted) {
        if (details.isEmpty()) {
            return List.of();
        }
        Map<String, Candidate> candidates = new HashMap<>();

        // 命题：一级标签与二级标签两个维度
        for (StatMapper.ComparisonDetailRow row : details) {
            if (!"P".equals(row.itemType())) {
                continue;
            }
            String l1 = firstNonBlank(row.sampleLabelL1(), row.answerLabelL1());
            String l2 = firstNonBlank(row.sampleLabelL2(), row.answerLabelL2());
            boolean error = !"OK".equals(row.conclusion());
            if (hasText(l1)) {
                Candidate c = candidate(candidates, "L1", l1);
                c.labelL1 = l1;
                c.totalCount++;
                if (error) {
                    c.recordError(row.conclusion());
                }
            }
            if (hasText(l2)) {
                Candidate c = candidate(candidates, "L2", l2);
                if (!hasText(c.labelL1)) {
                    c.labelL1 = l1;
                }
                c.labelL2 = l2;
                c.totalCount++;
                if (error) {
                    c.recordError(row.conclusion());
                }
            }
        }

        // 关系类型维度：分母 = 样例该类型关系数 × 提交人数 + 学生多余关系（RX）数
        Map<String, Long> sampleRelCounts = new HashMap<>();
        for (SampleMapper.SampleItemRow item : sampleMapper.listItems(exercise.sampleVersionId())) {
            if ("R".equals(item.itemType()) && hasText(item.relType())) {
                sampleRelCounts.merge(item.relType(), 1L, Long::sum);
            }
        }
        Map<String, Long> rxCounts = new HashMap<>();
        for (StatMapper.ComparisonDetailRow row : details) {
            if (!"R".equals(row.itemType())) {
                continue;
            }
            String relType = firstNonBlank(row.sampleRelType(), row.answerRelType());
            if (!hasText(relType)) {
                continue;
            }
            if ("RX".equals(row.conclusion())) {
                rxCounts.merge(relType, 1L, Long::sum);
            }
            if (!"OK".equals(row.conclusion())) {
                Candidate c = candidate(candidates, "REL_TYPE", relType);
                c.relType = relType;
                c.recordError(row.conclusion());
            }
        }
        Set<String> relTypes = new LinkedHashSet<>();
        relTypes.addAll(sampleRelCounts.keySet());
        relTypes.addAll(rxCounts.keySet());
        for (Candidate c : candidates.values()) {
            if ("REL_TYPE".equals(c.dimension) && hasText(c.relType)) {
                relTypes.add(c.relType);
            }
        }
        for (String relType : relTypes) {
            long sampleOpportunities = sampleRelCounts.getOrDefault(relType, 0L) * submitted;
            long rx = rxCounts.getOrDefault(relType, 0L);
            Candidate c = candidates.get("REL_TYPE:" + relType);
            if (c != null) {
                c.relType = relType;
                c.totalCount = sampleOpportunities + rx;
            }
        }

        List<Candidate> ranked = candidates.values().stream()
                .filter(c -> c.errorCount > 0 && c.totalCount > 0)
                .sorted((a, b) -> {
                    int cmp = b.errorRate().compareTo(a.errorRate());
                    if (cmp != 0) {
                        return cmp;
                    }
                    cmp = Long.compare(b.errorCount, a.errorCount);
                    if (cmp != 0) {
                        return cmp;
                    }
                    cmp = Integer.compare(DIMENSION_ORDER.get(a.dimension), DIMENSION_ORDER.get(b.dimension));
                    if (cmp != 0) {
                        return cmp;
                    }
                    return a.code.compareTo(b.code);
                })
                .limit(3)
                .toList();

        return ranked.stream()
                .map(c -> new StatVO.WeakPoint(
                        c.dimension,
                        c.code,
                        "L1".equals(c.dimension) || "L2".equals(c.dimension) ? c.labelL1 : null,
                        "L2".equals(c.dimension) ? c.labelL2 : null,
                        "REL_TYPE".equals(c.dimension) ? c.relType : null,
                        c.totalCount,
                        c.errorCount,
                        c.errorRate(),
                        c.typicalErrors()))
                .toList();
    }

    private Candidate candidate(Map<String, Candidate> candidates, String dimension, String code) {
        return candidates.computeIfAbsent(dimension + ":" + code,
                k -> new Candidate(dimension, code));
    }

    private String firstNonBlank(String first, String second) {
        if (hasText(first)) {
            return first;
        }
        return hasText(second) ? second : null;
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private static final class Candidate {
        private final String dimension;
        private final String code;
        private String labelL1;
        private String labelL2;
        private String relType;
        private long totalCount;
        private long errorCount;
        private final Map<String, Long> errorByConclusion = new HashMap<>();

        private Candidate(String dimension, String code) {
            this.dimension = dimension;
            this.code = code;
        }

        private void recordError(String conclusion) {
            errorCount++;
            if (conclusion != null) {
                errorByConclusion.merge(conclusion, 1L, Long::sum);
            }
        }

        private BigDecimal errorRate() {
            if (totalCount == 0) {
                return BigDecimal.ZERO.setScale(4, RoundingMode.HALF_UP);
            }
            return BigDecimal.valueOf(errorCount)
                    .divide(BigDecimal.valueOf(totalCount), 4, RoundingMode.HALF_UP);
        }

        private List<StatVO.TypicalError> typicalErrors() {
            return errorByConclusion.entrySet().stream()
                    .sorted(Comparator.<Map.Entry<String, Long>>comparingLong(Map.Entry::getValue)
                            .reversed()
                            .thenComparing(Map.Entry::getKey))
                    .limit(2)
                    .map(e -> new StatVO.TypicalError(e.getKey(), e.getValue()))
                    .toList();
        }
    }
}
