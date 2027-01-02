package com.xilitai.teach;

import com.xilitai.common.web.BusinessException;
import com.xilitai.common.web.ErrorCode;
import com.xilitai.teach.compare.CompareStrategy;
import com.xilitai.teach.compare.DefaultCompareStrategy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.when;

/**
 * AnswerService 提交与比对链路测试（D 域）。
 */
class AnswerServiceTest {

    private AnswerMapper answerMapper;
    private ExerciseMapper exerciseMapper;
    private SampleMapper sampleMapper;
    private CompareStrategy compareStrategy;
    private AnswerService answerService;

    @BeforeEach
    void setUp() {
        answerMapper = mock(AnswerMapper.class);
        exerciseMapper = mock(ExerciseMapper.class);
        sampleMapper = mock(SampleMapper.class);
        compareStrategy = new DefaultCompareStrategy();
        answerService = new AnswerService(answerMapper, exerciseMapper, sampleMapper, compareStrategy);
    }

    private ExerciseMapper.ExerciseRow publishedExercise() {
        return new ExerciseMapper.ExerciseRow(
                1, 1, "练习", OffsetDateTime.now().minusDays(1), OffsetDateTime.now().plusDays(1),
                3, "F1", 4L, OffsetDateTime.now(), "PUBLISHED", null);
    }

    @Test
    void 练习未发布时提交返回5001() {
        var unpublished = new ExerciseMapper.ExerciseRow(
                1, 1, "练习", OffsetDateTime.now().minusDays(1), OffsetDateTime.now().plusDays(1),
                3, "F1", null, null, "DRAFT", null);
        when(exerciseMapper.findExercise(1)).thenReturn(unpublished);
        when(exerciseMapper.countAccessibleTargetsForStudent(1, 5)).thenReturn(1L);

        assertThatThrownBy(() -> answerService.submitAnswer(5, 1, new AnswerRequest.SubmitAnswer(List.of())))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(5001));
    }

    @Test
    void 可重作次数用尽时返回5010() {
        when(exerciseMapper.findExercise(1)).thenReturn(publishedExercise());
        when(exerciseMapper.countAccessibleTargetsForStudent(1, 5)).thenReturn(1L);
        when(answerMapper.countSubmitted(1, 5)).thenReturn(3L); // maxAttempts=3，已提交 3 次

        assertThatThrownBy(() -> answerService.submitAnswer(5, 1, new AnswerRequest.SubmitAnswer(List.of())))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(5010));
    }

    @Test
    void 成功提交时生成比对结果() {
        when(exerciseMapper.findExercise(1)).thenReturn(publishedExercise());
        when(exerciseMapper.countAccessibleTargetsForStudent(1, 5)).thenReturn(1L);
        when(answerMapper.countSubmitted(1, 5)).thenReturn(0L);
        // 标准答案条目：2 命题 + 1 关系
        when(sampleMapper.listItems(1)).thenReturn(List.of(
                new SampleMapper.SampleItemRow(1, 1, "P", 1, 0, 10, "AS", null, null, null, null, "解释1"),
                new SampleMapper.SampleItemRow(2, 1, "P", 2, 10, 20, "SF", null, null, null, null, "解释2"),
                new SampleMapper.SampleItemRow(3, 1, "R", 1, null, null, null, null, "S", "2", "1", null)));

        when(answerMapper.findLatestAnswer(1, 5)).thenReturn(null);
        // 回填主键：insertAnswer 后 newAnswer.getAnswerId() = 1
        when(answerMapper.insertAnswer(any())).thenAnswer(inv -> {
            AnswerMapper.AnswerEntity a = inv.getArgument(0);
            a.setAnswerId(1);
            return 1;
        });
        when(answerMapper.insertComparison(any())).thenAnswer(inv -> {
            AnswerMapper.ComparisonEntity c = inv.getArgument(0);
            c.setComparisonId(1);
            return 1;
        });
        when(answerMapper.findAnswer(1)).thenReturn(
                new AnswerMapper.AnswerRow(1, 1, 5, 1, "SUBMITTED", null, null, 0, null));
        // 学生作答条目：2 命题 + 1 关系（全部正确）
        when(answerMapper.listAnswerItems(1)).thenReturn(List.of(
                new AnswerMapper.AnswerItemRow(1, 1, "P", 1, 0, 10, "AS", null, null, null, null),
                new AnswerMapper.AnswerItemRow(2, 1, "P", 2, 10, 20, "SF", null, null, null, null),
                new AnswerMapper.AnswerItemRow(3, 1, "R", 1, null, null, null, null, "S", "2", "1")));

        var result = answerService.submitAnswer(5, 1, new AnswerRequest.SubmitAnswer(List.of()));

        assertThat(result.answerId()).isEqualTo(1);
        assertThat(result.status()).isEqualTo("SUBMITTED");
    }

    @Test
    void 未提交时查看比对返回5008() {
        when(exerciseMapper.findExercise(1)).thenReturn(publishedExercise());
        when(exerciseMapper.countAccessibleTargetsForStudent(1, 5)).thenReturn(1L);
        when(answerMapper.findLatestSubmittedAnswer(1, 5)).thenReturn(null);

        assertThatThrownBy(() -> answerService.getComparison(5, 1))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(5008));
    }

    @Test
    void 不在发布对象内时返回1002() {
        when(exerciseMapper.findExercise(1)).thenReturn(publishedExercise());
        when(exerciseMapper.countAccessibleTargetsForStudent(1, 5)).thenReturn(0L);

        assertThatThrownBy(() -> answerService.submitAnswer(5, 1, new AnswerRequest.SubmitAnswer(List.of())))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(1002));
    }

    @Test
    void 同类型序号重复返回9002而不同类可共存() {
        var duplicated = List.of(
                new AnswerRequest.AnswerItem("P", 1, 0, 5, "AS", null, null, null, null),
                new AnswerRequest.AnswerItem("P", 1, 5, 10, "SF", null, null, null, null));
        assertThatThrownBy(() -> answerService.saveAnswer(5, 1, new AnswerRequest.SubmitAnswer(duplicated)))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(9002));

        when(exerciseMapper.findExercise(1)).thenReturn(publishedExercise());
        when(exerciseMapper.countAccessibleTargetsForStudent(1, 5)).thenReturn(1L);
        when(answerMapper.findLatestAnswer(1, 5)).thenReturn(null);
        when(answerMapper.insertAnswer(any())).thenAnswer(inv -> {
            AnswerMapper.AnswerEntity a = inv.getArgument(0);
            a.setAnswerId(11);
            return 11;
        });
        var mixed = List.of(
                new AnswerRequest.AnswerItem("P", 1, 0, 5, "AS", null, null, null, null),
                new AnswerRequest.AnswerItem("R", 1, null, null, null, null, "S", "1", "1"));
        assertThat(answerService.saveAnswer(5, 1, new AnswerRequest.SubmitAnswer(mixed))).isEqualTo(11);
        verify(answerMapper, times(2)).insertAnswerItem(any());
    }

    private ExerciseMapper.ExerciseRow exerciseWithPolicy(String policy, OffsetDateTime closeAt) {
        return new ExerciseMapper.ExerciseRow(
                1, 1, "练习", OffsetDateTime.now().minusDays(1), closeAt,
                3, policy, 4L, OffsetDateTime.now(), "PUBLISHED", null);
    }

    private void stubSubmittedAnswer(ExerciseMapper.ExerciseRow exercise) {
        when(exerciseMapper.findExercise(1)).thenReturn(exercise);
        when(exerciseMapper.countAccessibleTargetsForStudent(1, 5)).thenReturn(1L);
        when(answerMapper.findLatestSubmittedAnswer(1, 5)).thenReturn(
                new AnswerMapper.AnswerRow(10, 1, 5, 1, "SUBMITTED", null,
                        OffsetDateTime.now(), 0, null));
    }

    private AnswerMapper.ComparisonRow comparisonRow() {
        return new AnswerMapper.ComparisonRow(20, 10, 1,
                "{\"OK\":1,\"MI\":0}", "{\"RM\":0}", OffsetDateTime.now());
    }

    @Test
    void N策略查看返回5009() {
        stubSubmittedAnswer(exerciseWithPolicy("N1", OffsetDateTime.now().plusDays(1)));

        assertThatThrownBy(() -> answerService.getComparison(5, 1))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(5009));
    }

    @Test
    void S策略仅返回统计汇总不返回逐条() {
        stubSubmittedAnswer(exerciseWithPolicy("S1", OffsetDateTime.now().plusDays(1)));
        when(answerMapper.findComparison(10)).thenReturn(comparisonRow());

        var result = answerService.getComparison(5, 1);

        assertThat(result.items()).isEmpty();
        assertThat(result.propCounts()).hasSize(2);
        assertThat(result.propCounts().get(0).code()).isEqualTo("OK");
        verify(answerMapper, never()).listComparisonItems(20);
        verify(answerMapper).recordView(eq(10L), any());
    }

    @Test
    void F2截止前返回5009截止后可看且返回解释说明() {
        var beforeClose = exerciseWithPolicy("F2", OffsetDateTime.now().plusDays(1));
        stubSubmittedAnswer(beforeClose);
        assertThatThrownBy(() -> answerService.getComparison(5, 1))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(5009));
        verify(answerMapper, never()).recordView(anyLong(), any());

        var afterClose = exerciseWithPolicy("F2", OffsetDateTime.now().minusMinutes(1));
        stubSubmittedAnswer(afterClose);
        when(answerMapper.findComparison(10)).thenReturn(comparisonRow());
        when(answerMapper.listComparisonItems(20)).thenReturn(List.of(
                new AnswerMapper.ComparisonItemRow(1, 20, "P", "1", "1", "OK", "1"),
                new AnswerMapper.ComparisonItemRow(2, 20, "P", null, "2", "MI", "2")));
        when(sampleMapper.listItems(1)).thenReturn(List.of(
                new SampleMapper.SampleItemRow(1, 1, "P", 1, 0, 10, "AS", null, null, null, null, "解释1"),
                new SampleMapper.SampleItemRow(2, 1, "P", 2, 10, 20, "SF", null, null, null, null, null)));

        var result = answerService.getComparison(5, 1);

        assertThat(result.items()).hasSize(2);
        assertThat(result.items().get(0).explanation()).isEqualTo("解释1");
        assertThat(result.items().get(1).explanation()).isNull();
    }
}
