package com.xilitai.teach;

import com.xilitai.classes.mapper.ClassMapper;
import com.xilitai.classes.model.ClassInfo;
import com.xilitai.common.web.BusinessException;
import com.xilitai.user.mapper.UserMapper;
import com.xilitai.user.model.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ExerciseServiceTest {

    private ExerciseMapper exerciseMapper;
    private SampleMapper sampleMapper;
    private ClassMapper classMapper;
    private UserMapper userMapper;
    private ExerciseService exerciseService;

    @BeforeEach
    void setUp() {
        exerciseMapper = mock(ExerciseMapper.class);
        sampleMapper = mock(SampleMapper.class);
        classMapper = mock(ClassMapper.class);
        userMapper = mock(UserMapper.class);
        exerciseService = new ExerciseService(exerciseMapper, sampleMapper, classMapper, userMapper);
    }

    private void stubFrozenOwnSample() {
        when(sampleMapper.findVersion(1)).thenReturn(new SampleMapper.SampleVersionRow(
                1, 1, 1, "v1.2", "text", 4L, OffsetDateTime.now(), 0));
        when(sampleMapper.findSample(1)).thenReturn(new SampleMapper.SampleRow(
                1, "样例", 4L, "A", null, "SOLIDIFIED", 1));
    }

    private void stubInsertGeneratedKeys() {
        when(exerciseMapper.insertExercise(any())).thenAnswer(inv -> {
            ExerciseMapper.ExerciseEntity e = inv.getArgument(0);
            e.setExerciseId(10);
            return 1;
        });
        AtomicLong targetId = new AtomicLong(0);
        when(exerciseMapper.insertTarget(any())).thenAnswer(inv -> {
            ExerciseMapper.TargetEntity t = inv.getArgument(0);
            t.setTargetId(targetId.incrementAndGet());
            return 1;
        });
    }

    private ClassInfo ownedClass(long classId, long teacherId) {
        ClassInfo c = new ClassInfo();
        c.setClassId(classId);
        c.setTeacherId(teacherId);
        return c;
    }

    private User activeUser(long userId) {
        User u = new User();
        u.setUserId(userId);
        u.setStatus("ACTIVE");
        return u;
    }

    private ExerciseRequest.PublishExercise request(String title, List<ExerciseRequest.Target> targets) {
        return new ExerciseRequest.PublishExercise(
                1L, title, OffsetDateTime.now().plusHours(1), OffsetDateTime.now().plusDays(1),
                2, "F1", targets);
    }

    @Test
    void 发布逐对象部分成功并记录失败原因() {
        stubFrozenOwnSample();
        stubInsertGeneratedKeys();
        when(classMapper.findById(1L)).thenReturn(ownedClass(1L, 4L));
        when(classMapper.findById(99L)).thenReturn(null);
        when(userMapper.findById(5L)).thenReturn(activeUser(5L));
        when(userMapper.countActiveRole(5L, "STUDENT")).thenReturn(1L);
        when(exerciseMapper.countActiveMembershipInTeacherClass(5L, 4L)).thenReturn(1L);

        var req = request("合同练习", List.of(
                new ExerciseRequest.Target("C", 1L, null),
                new ExerciseRequest.Target("S", null, 5L),
                new ExerciseRequest.Target("C", 99L, null),
                new ExerciseRequest.Target("S", null, 5L)));

        var result = exerciseService.publishExercise(4L, req);

        assertThat(result.exerciseId()).isEqualTo(10);
        assertThat(result.succeeded()).hasSize(2);
        assertThat(result.failed()).hasSize(2);
        assertThat(result.failed().get(0).failReason()).isEqualTo("班级不存在");
        assertThat(result.failed().get(1).failReason()).isEqualTo("同一练习重复发布");
        verify(exerciseMapper).markPublished(eq(10L), eq(4L), any());

        ArgumentCaptor<ExerciseMapper.TargetEntity> captor = ArgumentCaptor.forClass(ExerciseMapper.TargetEntity.class);
        verify(exerciseMapper, org.mockito.Mockito.times(4)).insertTarget(captor.capture());
        assertThat(captor.getAllValues().get(0).getStatus()).isEqualTo(TeachStatus.TARGET_PENDING);
        assertThat(captor.getAllValues().get(2).getStatus()).isEqualTo(TeachStatus.TARGET_FAILED);
        assertThat(captor.getAllValues().get(2).getFailReason()).isEqualTo("班级不存在");
        assertThat(captor.getAllValues().get(3).getFailReason()).isEqualTo("同一练习重复发布");
    }

    @Test
    void 学生离班与不在本人班级分别记录失败原因() {
        stubFrozenOwnSample();
        stubInsertGeneratedKeys();
        when(userMapper.findById(5L)).thenReturn(activeUser(5L));
        when(userMapper.countActiveRole(5L, "STUDENT")).thenReturn(1L);
        when(exerciseMapper.countActiveMembershipInTeacherClass(5L, 4L)).thenReturn(0L);
        when(exerciseMapper.countAnyMembershipInTeacherClass(5L, 4L)).thenReturn(1L);
        when(userMapper.findById(6L)).thenReturn(activeUser(6L));
        when(userMapper.countActiveRole(6L, "STUDENT")).thenReturn(1L);
        when(exerciseMapper.countActiveMembershipInTeacherClass(6L, 4L)).thenReturn(0L);
        when(exerciseMapper.countAnyMembershipInTeacherClass(6L, 4L)).thenReturn(0L);

        var result = exerciseService.publishExercise(4L, request("练习", List.of(
                new ExerciseRequest.Target("S", null, 5L),
                new ExerciseRequest.Target("S", null, 6L))));

        assertThat(result.succeeded()).isEmpty();
        assertThat(result.failed()).extracting(ExerciseVO.TargetResult::failReason)
                .containsExactly("学生已离班", "学生不在本人班级");
    }

    @Test
    void 非本人班级越权返回1002() {
        stubFrozenOwnSample();
        stubInsertGeneratedKeys();
        when(classMapper.findById(1L)).thenReturn(ownedClass(1L, 99L));

        assertThatThrownBy(() -> exerciseService.publishExercise(4L, request("练习", List.of(
                new ExerciseRequest.Target("C", 1L, null)))))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(1002));
    }

    @Test
    void 发布校验标题长度与未固化样例() {
        assertThatThrownBy(() -> exerciseService.publishExercise(4L,
                request("x".repeat(129), List.of(new ExerciseRequest.Target("C", 1L, null)))))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(9002));

        when(sampleMapper.findVersion(1)).thenReturn(new SampleMapper.SampleVersionRow(
                1, 1, 1, "v1", "text", null, null, 0));
        when(sampleMapper.findSample(1)).thenReturn(new SampleMapper.SampleRow(
                1, "样例", 4L, "A", null, "DRAFT", 1));
        assertThatThrownBy(() -> exerciseService.publishExercise(4L,
                request("练习", List.of(new ExerciseRequest.Target("C", 1L, null)))))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(5004));
    }

    @Test
    void 教师仅可查看本人练习且学生详情不返回解释说明() {
        var row = new ExerciseMapper.ExerciseRow(
                1, 1, "练习", OffsetDateTime.now().minusHours(1), OffsetDateTime.now().plusDays(1),
                2, "F1", 4L, OffsetDateTime.now(), "PUBLISHED", null);
        when(exerciseMapper.findExercise(1)).thenReturn(row);
        when(sampleMapper.findVersion(1)).thenReturn(new SampleMapper.SampleVersionRow(
                1, 1, 1, "v1.2", "原文", 4L, OffsetDateTime.now(), 0));
        when(sampleMapper.listItems(1)).thenReturn(List.of(
                new SampleMapper.SampleItemRow(1, 1, "P", 1, 0, 2, "AS", null, null, null, null, "解释")));

        var teacherDetail = exerciseService.getExercise(1, 4L, "TEACHER");
        assertThat(teacherDetail.answerItems().get(0).explanation()).isEqualTo("解释");
        assertThat(teacherDetail.textSnapshot()).isEqualTo("原文");

        assertThatThrownBy(() -> exerciseService.getExercise(1, 99L, "TEACHER"))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(1002));

        when(exerciseMapper.countAccessibleTargetsForStudent(1, 5)).thenReturn(1L);
        var studentDetail = exerciseService.getExercise(1, 5L, "STUDENT");
        assertThat(studentDetail.answerItems().get(0).explanation()).isNull();

        when(exerciseMapper.countAccessibleTargetsForStudent(1, 6)).thenReturn(0L);
        assertThatThrownBy(() -> exerciseService.getExercise(1, 6L, "STUDENT"))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(1002));
    }

    @Test
    void 学生已撤回练习详情返回5001() {
        var row = new ExerciseMapper.ExerciseRow(
                1, 1, "练习", OffsetDateTime.now().minusHours(1), OffsetDateTime.now().plusDays(1),
                2, "F1", 4L, OffsetDateTime.now(), "WITHDRAWN", null);
        when(exerciseMapper.findExercise(1)).thenReturn(row);
        when(exerciseMapper.countAccessibleTargetsForStudent(1, 5)).thenReturn(1L);

        assertThatThrownBy(() -> exerciseService.getExercise(1, 5L, "STUDENT"))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(5001));
    }

    @Test
    void 撤回仅发布人可操作且幂等() {
        var row = new ExerciseMapper.ExerciseRow(
                1, 1, "练习", OffsetDateTime.now().minusHours(1), OffsetDateTime.now().plusDays(1),
                2, "F1", 4L, OffsetDateTime.now(), "PUBLISHED", null);
        when(exerciseMapper.findExercise(1)).thenReturn(row);

        assertThatThrownBy(() -> exerciseService.withdraw(1, 9L))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(1002));

        exerciseService.withdraw(1, 4L);
        verify(exerciseMapper).updateExerciseStatus(1L, TeachStatus.EXERCISE_WITHDRAWN);

        var withdrawn = new ExerciseMapper.ExerciseRow(
                1, 1, "练习", OffsetDateTime.now().minusHours(1), OffsetDateTime.now().plusDays(1),
                2, "F1", 4L, OffsetDateTime.now(), "WITHDRAWN", null);
        when(exerciseMapper.findExercise(1)).thenReturn(withdrawn);
        exerciseService.withdraw(1, 4L);
    }

    @Test
    void 学生练习列表委托映射层() {
        var row = new ExerciseMapper.ExerciseRow(
                2, 1, "练习", OffsetDateTime.now(), OffsetDateTime.now().plusDays(1),
                1, "N1", 4L, OffsetDateTime.now(), "PUBLISHED", null);
        when(exerciseMapper.listExercisesForStudent(5L, 0, 20)).thenReturn(List.of(row));
        when(exerciseMapper.countExercisesForStudent(5L)).thenReturn(1L);

        assertThat(exerciseService.listExercisesForStudent(5L, 1, 20))
                .extracting(ExerciseVO.ExerciseSummary::exerciseId).containsExactly(2L);
        assertThat(exerciseService.countExercisesForStudent(5L)).isEqualTo(1L);
    }
}
