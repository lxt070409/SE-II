package com.xilitai.teach;

import com.xilitai.classes.mapper.ClassMapper;
import com.xilitai.classes.model.ClassInfo;
import com.xilitai.common.web.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class StatServiceTest {

    private StatMapper statMapper;
    private ClassMapper classMapper;
    private ExerciseMapper exerciseMapper;
    private SampleMapper sampleMapper;
    private StatService statService;

    @BeforeEach
    void setUp() {
        statMapper = mock(StatMapper.class);
        classMapper = mock(ClassMapper.class);
        exerciseMapper = mock(ExerciseMapper.class);
        sampleMapper = mock(SampleMapper.class);
        statService = new StatService(statMapper, classMapper, exerciseMapper, sampleMapper);
    }

    private ClassInfo ownedClass(long teacherId) {
        ClassInfo c = new ClassInfo();
        c.setClassId(1L);
        c.setTeacherId(teacherId);
        return c;
    }

    private ExerciseMapper.ExerciseRow exercise() {
        return new ExerciseMapper.ExerciseRow(
                1, 1, "练习", OffsetDateTime.now().minusDays(1), OffsetDateTime.now().plusDays(1),
                2, "F1", 4L, OffsetDateTime.now(), "PUBLISHED", null);
    }

    private StatMapper.ComparisonDetailRow prop(String conclusion,
                                               String sampleL1, String sampleL2,
                                               String answerL1, String answerL2) {
        return new StatMapper.ComparisonDetailRow(
                10, "P", "1", "1", conclusion,
                answerL1, answerL2, null, sampleL1, sampleL2, null);
    }

    private StatMapper.ComparisonDetailRow rel(String conclusion,
                                               String sampleType, String answerType) {
        return new StatMapper.ComparisonDetailRow(
                10, "R", "1", "1", conclusion,
                null, null, answerType, null, null, sampleType);
    }

    @Test
    void 班级不存在或非本人班级拒绝统计() {
        when(classMapper.findById(1L)).thenReturn(null);
        assertThatThrownBy(() -> statService.getClassStats(1, 1, 4))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(2010));

        when(classMapper.findById(1L)).thenReturn(ownedClass(99L));
        assertThatThrownBy(() -> statService.getClassStats(1, 1, 4))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(1002));

        when(classMapper.findById(1L)).thenReturn(ownedClass(4L));
        when(exerciseMapper.findExercise(1)).thenReturn(null);
        assertThatThrownBy(() -> statService.getClassStats(1, 1, 4))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(5005));
    }

    @Test
    void 样本不足时只统计完成情况与平均完整度并清空薄弱点() {
        when(classMapper.findById(1L)).thenReturn(ownedClass(4L));
        when(exerciseMapper.findExercise(1)).thenReturn(exercise());
        when(statMapper.listExpectedStudentIds(1)).thenReturn(List.of(5L, 6L, 7L, 8L));
        when(statMapper.listLatestSubmittedAnswers(1, 1)).thenReturn(List.of(
                new StatMapper.SubmittedAnswerRow(10, 5, new BigDecimal("75.00"))));
        when(statMapper.listComparisonDetails(List.of(10L))).thenReturn(List.of(
                prop("LD", "SM", "SM-C", "GM", null)));

        var stats = statService.getClassStats(1, 1, 4);

        assertThat(stats.expectedStudents()).isEqualTo(4);
        assertThat(stats.submittedStudents()).isEqualTo(1);
        assertThat(stats.unsubmittedStudentIds()).containsExactly(6L, 7L, 8L);
        assertThat(stats.averageCompleteness()).isEqualByComparingTo("75.00");
        assertThat(stats.sampleInsufficient()).isTrue();
        assertThat(stats.weakPoints()).isEmpty();
        assertThat(stats.conclusionCounts()).extracting(StatVO.ConclusionCount::conclusion)
                .containsExactly("LD");
    }

    @Test
    void 无提交时平均完整度为零且不生成薄弱点() {
        when(classMapper.findById(1L)).thenReturn(ownedClass(4L));
        when(exerciseMapper.findExercise(1)).thenReturn(exercise());
        when(statMapper.listExpectedStudentIds(1)).thenReturn(List.of(5L, 6L, 7L));
        when(statMapper.listLatestSubmittedAnswers(1, 1)).thenReturn(List.of());

        var stats = statService.getClassStats(1, 1, 4);

        assertThat(stats.submittedStudents()).isZero();
        assertThat(stats.unsubmittedStudentIds()).containsExactly(5L, 6L, 7L);
        assertThat(stats.averageCompleteness()).isEqualByComparingTo("0.00");
        assertThat(stats.sampleInsufficient()).isTrue();
        assertThat(stats.weakPoints()).isEmpty();
        verify(statMapper, never()).listComparisonDetails(anyList());
    }

    @Test
    void 样本足够时按非OK占比排序薄弱点Top3并统计典型错误() {
        when(classMapper.findById(1L)).thenReturn(ownedClass(4L));
        when(exerciseMapper.findExercise(1)).thenReturn(exercise());
        when(statMapper.listExpectedStudentIds(1)).thenReturn(List.of(5L, 6L, 7L));
        when(statMapper.listLatestSubmittedAnswers(1, 1)).thenReturn(List.of(
                new StatMapper.SubmittedAnswerRow(10, 5, new BigDecimal("80.00")),
                new StatMapper.SubmittedAnswerRow(11, 6, new BigDecimal("90.00"))));
        when(statMapper.listComparisonDetails(List.of(10L, 11L))).thenReturn(List.of(
                prop("OK", "SM", "SM-C", "SM", "SM-C"),
                prop("LD", "SM", "SM-C", "GM", null),
                prop("MI", "SM", "SM-C", "SM", "SM-C"),
                prop("MI", "GM", "GM-L", "GM", "GM-L"),
                rel("RM", "S", "S"),
                rel("RX", null, "S")));
        when(sampleMapper.listItems(1)).thenReturn(List.of(
                new SampleMapper.SampleItemRow(1, 1, "R", 1, null, null, null, null, "S", "1", "2", "x"),
                new SampleMapper.SampleItemRow(2, 1, "R", 2, null, null, null, null, "S", "2", "3", "x")));

        var stats = statService.getClassStats(1, 1, 4);

        assertThat(stats.sampleInsufficient()).isFalse();
        assertThat(stats.averageCompleteness()).isEqualByComparingTo("85.00");
        assertThat(stats.weakPoints()).hasSize(3);
        // GM 1/1=100%，GM-L 1/1=100%，SM 2/3≈66.67%（LD+MI，典型错误各1）
        assertThat(stats.weakPoints().get(0).dimension()).isEqualTo("L1");
        assertThat(stats.weakPoints().get(0).code()).isEqualTo("GM");
        assertThat(stats.weakPoints().get(0).errorRate()).isEqualByComparingTo("1.0000");
        assertThat(stats.weakPoints().get(1).dimension()).isEqualTo("L2");
        assertThat(stats.weakPoints().get(1).code()).isEqualTo("GM-L");
        var sm = stats.weakPoints().get(2);
        assertThat(sm.dimension()).isEqualTo("L1");
        assertThat(sm.code()).isEqualTo("SM");
        assertThat(sm.errorCount()).isEqualTo(2);
        assertThat(sm.errorRate()).isEqualByComparingTo("0.6667");
        assertThat(sm.typicalErrors()).extracting(StatVO.TypicalError::conclusion)
                .containsExactly("LD", "MI");
    }

    @Test
    void 关系维度分母包含样例关系机会数并统计RX() {
        when(classMapper.findById(1L)).thenReturn(ownedClass(4L));
        when(exerciseMapper.findExercise(1)).thenReturn(exercise());
        when(statMapper.listExpectedStudentIds(1)).thenReturn(List.of(5L, 6L, 7L));
        when(statMapper.listLatestSubmittedAnswers(1, 1)).thenReturn(List.of(
                new StatMapper.SubmittedAnswerRow(10, 5, new BigDecimal("100.00")),
                new StatMapper.SubmittedAnswerRow(11, 6, new BigDecimal("100.00"))));
        when(statMapper.listComparisonDetails(List.of(10L, 11L))).thenReturn(List.of(
                rel("RM", "S", "S"),
                rel("RX", null, "A")));
        when(sampleMapper.listItems(1)).thenReturn(List.of(
                new SampleMapper.SampleItemRow(1, 1, "P", 1, 0, 1, "AS", null, null, null, null, "x"),
                new SampleMapper.SampleItemRow(2, 1, "R", 1, null, null, null, null, "S", "1", "1", "x")));

        var stats = statService.getClassStats(1, 1, 4);

        var s = stats.weakPoints().stream().filter(w -> "S".equals(w.relType())).findFirst().orElseThrow();
        // 样例 1 条 S 关系 × 提交 2 人 = 2；错误 1 次
        assertThat(s.dimension()).isEqualTo("REL_TYPE");
        assertThat(s.totalCount()).isEqualTo(2);
        assertThat(s.errorCount()).isEqualTo(1);
        assertThat(s.errorRate()).isEqualByComparingTo("0.5000");
        assertThat(s.typicalErrors()).extracting(StatVO.TypicalError::conclusion).containsExactly("RM");

        var a = stats.weakPoints().stream().filter(w -> "A".equals(w.relType())).findFirst().orElseThrow();
        assertThat(a.totalCount()).isEqualTo(1);
        assertThat(a.errorCount()).isEqualTo(1);
        assertThat(a.errorRate()).isEqualByComparingTo("1.0000");
    }
}
