package com.xilitai.teach;

import com.xilitai.common.web.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.OffsetDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FollowupServiceTest {

    private FollowupMapper followupMapper;
    private ExerciseMapper exerciseMapper;
    private SampleMapper sampleMapper;
    private FollowupService followupService;

    @BeforeEach
    void setUp() {
        followupMapper = mock(FollowupMapper.class);
        exerciseMapper = mock(ExerciseMapper.class);
        sampleMapper = mock(SampleMapper.class);
        followupService = new FollowupService(followupMapper, exerciseMapper, sampleMapper);
    }

    private ExerciseMapper.ExerciseRow exercise(long publishedBy) {
        return new ExerciseMapper.ExerciseRow(
                1, 1, "原练习",
                OffsetDateTime.now().minusDays(1), OffsetDateTime.now().plusDays(1),
                2, "F1", publishedBy, OffsetDateTime.now(), "PUBLISHED", null);
    }

    private SampleMapper.SampleRow sample(long createdBy) {
        return new SampleMapper.SampleRow(2, "样例", createdBy, "A", null, "SOLIDIFIED", 1);
    }

    private SampleMapper.SampleVersionRow version(OffsetDateTime frozenAt) {
        return new SampleMapper.SampleVersionRow(11, 2, 1, "GUIDE-2026.1",
                "正文", 4L, frozenAt, 0);
    }

    private FollowupRequest.Create request() {
        return new FollowupRequest.Create(1L, "L", "SM-C", 11L, "跟进练习", null, null, null, null, null);
    }

    @Test
    void 非法薄弱点类型或空代码拒绝() {
        assertThatThrownBy(() -> followupService.listCandidates(4, "X", "SM"))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(9002));
        assertThatThrownBy(() -> followupService.listCandidates(4, "L", "  "))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(9002));
    }

    @Test
    void 标签薄弱点解析一级与二级代码() {
        when(followupMapper.listCandidateSamples(4, "L", "SM-C", "SM", "C"))
                .thenReturn(List.of(new FollowupMapper.CandidateRow(2, 11, "样例", "GUIDE-2026.1", 3)));

        var list = followupService.listCandidates(4, "L", "SM-C");

        assertThat(list.total()).isEqualTo(1);
        assertThat(list.items().get(0).coverCount()).isEqualTo(3);
        verify(followupMapper).listCandidateSamples(4, "L", "SM-C", "SM", "C");
    }

    @Test
    void 关系薄弱点不解析标签() {
        when(followupMapper.listCandidateSamples(4, "R", "M", null, null))
                .thenReturn(List.of(new FollowupMapper.CandidateRow(2, 11, "样例", "GUIDE-2026.1", 1)));

        followupService.listCandidates(4, "R", "M");

        verify(followupMapper).listCandidateSamples(4, "R", "M", null, null);
    }

    @Test
    void 原练习不存在或非本人发布拒绝() {
        when(exerciseMapper.findExercise(1)).thenReturn(null);
        assertThatThrownBy(() -> followupService.create(4, request()))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(5005));

        when(exerciseMapper.findExercise(1)).thenReturn(exercise(99L));
        assertThatThrownBy(() -> followupService.create(4, request()))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(1002));
    }

    @Test
    void 样例非本人或未固化拒绝() {
        when(exerciseMapper.findExercise(1)).thenReturn(exercise(4L));

        when(sampleMapper.findVersion(11L)).thenReturn(null);
        assertThatThrownBy(() -> followupService.create(4, request()))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(5003));

        when(sampleMapper.findVersion(11L)).thenReturn(version(OffsetDateTime.now()));
        when(sampleMapper.findSample(2L)).thenReturn(sample(99L));
        assertThatThrownBy(() -> followupService.create(4, request()))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(1002));

        when(sampleMapper.findSample(2L)).thenReturn(sample(4L));
        when(sampleMapper.findVersion(11L)).thenReturn(version(null));
        assertThatThrownBy(() -> followupService.create(4, request()))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(5004));
    }

    @Test
    void 样例未覆盖薄弱点拒绝() {
        when(exerciseMapper.findExercise(1)).thenReturn(exercise(4L));
        when(sampleMapper.findVersion(11L)).thenReturn(version(OffsetDateTime.now()));
        when(sampleMapper.findSample(2L)).thenReturn(sample(4L));
        when(followupMapper.countCandidateItems(11L, "L", "SM-C", "SM", "C")).thenReturn(0L);

        assertThatThrownBy(() -> followupService.create(4, request()))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(9002));
    }

    @Test
    void 成功生成派生练习草稿并写跟进记录() {
        when(exerciseMapper.findExercise(1)).thenReturn(exercise(4L));
        when(sampleMapper.findVersion(11L)).thenReturn(version(OffsetDateTime.now()));
        when(sampleMapper.findSample(2L)).thenReturn(sample(4L));
        when(followupMapper.countCandidateItems(11L, "L", "SM-C", "SM", "C")).thenReturn(2L);

        var result = followupService.create(4, request());

        assertThat(result.sourceExerciseId()).isEqualTo(1L);
        assertThat(result.weakPointType()).isEqualTo("L");
        assertThat(result.weakPointCode()).isEqualTo("SM-C");

        // 派生练习应为 DRAFT，source_exercise_id 指向原练习
        ArgumentCaptor<ExerciseMapper.ExerciseEntity> captor =
                ArgumentCaptor.forClass(ExerciseMapper.ExerciseEntity.class);
        verify(exerciseMapper).insertExercise(captor.capture());
        ExerciseMapper.ExerciseEntity draft = captor.getValue();
        assertThat(draft.getStatus()).isEqualTo(TeachStatus.EXERCISE_DRAFT);
        assertThat(draft.getCreatedBy()).isEqualTo(4L);
        assertThat(draft.getPublishedBy()).isNull();
        assertThat(draft.getPublishedAt()).isNull();
        assertThat(draft.getSourceExerciseId()).isEqualTo(1L);
        assertThat(draft.getTitle()).isEqualTo("跟进练习");
        verify(followupMapper).insertFollowup(any(FollowupMapper.FollowupEntity.class));
    }

    @Test
    void 时间窗非法时拒绝() {
        when(exerciseMapper.findExercise(1)).thenReturn(exercise(4L));
        when(sampleMapper.findVersion(11L)).thenReturn(version(OffsetDateTime.now()));
        when(sampleMapper.findSample(2L)).thenReturn(sample(4L));
        when(followupMapper.countCandidateItems(11L, "L", "SM-C", "SM", "C")).thenReturn(1L);

        var bad = new FollowupRequest.Create(1L, "L", "SM-C", 11L, "跟进练习", null,
                OffsetDateTime.now().plusDays(1), OffsetDateTime.now(), null, null);

        assertThatThrownBy(() -> followupService.create(4, bad))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(5006));
    }
}
