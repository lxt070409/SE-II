package com.xilitai.teach;

import com.xilitai.adjudication.service.FrozenSnapshotQueryService;
import com.xilitai.common.security.AuthUserContext;
import com.xilitai.common.security.SecurityService;
import com.xilitai.common.web.BusinessException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * D 域教学侧权限矩阵专项验证（M3 横向职责：A+D 权限矩阵集成）。
 *
 * <p>双层断言口径（对齐 {@code AdminRoleConvergenceTest}）：
 * <ol>
 *   <li><b>Controller 层角色断言</b>：通过 {@link SecurityService#requireRole}/{@code requireAnyRole}
 *       按「激活角色」判定，兼任账号非 TEACHER/STUDENT 身份即 1002，且不触达 Service。</li>
 *   <li><b>Service 层范围断言</b>：在角色通过后，再按 owner / 任课班级 / 学生归属收敛数据可见范围，
 *       越权访问他人数据返回 1002。</li>
 * </ol>
 *
 * <p>覆盖 D 域全部 5 个 Controller（Sample/Exercise/Answer/Stat/Followup）的角色入口，
 * 以及 Sample/Exercise/Answer 的 owner 归属与班级/学生范围断言。</p>
 */
@DisplayName("D 域教学侧权限矩阵（Controller 角色 + Service 范围双重断言）")
class TeachAuthorizationTest {

    private static final List<String> TEACHER_ROLES = List.of("TEACHER");
    private static final List<String> STUDENT_ROLES = List.of("STUDENT");
    private static final List<String> MULTI_ROLES = List.of("ADMIN", "TEACHER");

    private final SecurityService securityService = new SecurityService();

    // ---- Controller 层依赖（Service 全部 mock，验证「不触达 Service」）----
    private final SampleService sampleService = mock(SampleService.class);
    private final ExerciseService exerciseService = mock(ExerciseService.class);
    private final AnswerService answerService = mock(AnswerService.class);
    private final StatService statService = mock(StatService.class);
    private final FollowupService followupService = mock(FollowupService.class);
    private final FrozenSnapshotQueryService frozenSnapshotQueryService = mock(FrozenSnapshotQueryService.class);

    private final SampleController sampleController =
            new SampleController(sampleService, securityService, frozenSnapshotQueryService);
    private final ExerciseController exerciseController =
            new ExerciseController(exerciseService, securityService);
    private final AnswerController answerController =
            new AnswerController(answerService, securityService);
    private final StatController statController =
            new StatController(statService, securityService);
    private final FollowupController followupController =
            new FollowupController(followupService, securityService);

    private static AuthUserContext ctx(long userId, List<String> roles, String activeRole) {
        return new AuthUserContext(userId, roles, activeRole);
    }

    private static AuthUserContext teacher() {
        return ctx(4L, TEACHER_ROLES, "TEACHER");
    }

    private static AuthUserContext student() {
        return ctx(5L, STUDENT_ROLES, "STUDENT");
    }

    private static void assertForbidden(org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOfSatisfying(BusinessException.class,
                ex -> assertThat(ex.getCode()).isEqualTo(1002));
    }

    private static void assertUnauthorized(org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOfSatisfying(BusinessException.class,
                ex -> assertThat(ex.getCode()).isEqualTo(1001));
    }

    // ------------------------------------------------------------------ Controller 层角色断言

    @Test
    @DisplayName("Controller 角色断言：学生身份访问教师专属端点一律 1002 且不触达 Service")
    void studentDeniedOnTeacherOnlyEndpoints() {
        AuthUserContext student = student();

        assertForbidden(() -> sampleController.list(student, 1, 20));
        assertForbidden(() -> sampleController.create(student, null));
        assertForbidden(() -> sampleController.createFromFreeze(student, null));
        assertForbidden(() -> sampleController.detail(student, 1L));
        assertForbidden(() -> sampleController.freeze(student, 1L, null));
        assertForbidden(() -> exerciseController.publish(student, null));
        assertForbidden(() -> exerciseController.withdraw(student, 1L));
        assertForbidden(() -> statController.stats(student, 1L, 1L));
        assertForbidden(() -> followupController.candidates(student, "L", "SM"));
        assertForbidden(() -> followupController.create(student, null));

        verifyNoInteractions(sampleService, exerciseService, statService, followupService);
    }

    @Test
    @DisplayName("Controller 角色断言：教师身份访问学生专属端点一律 1002 且不触达 Service")
    void teacherDeniedOnStudentOnlyEndpoints() {
        AuthUserContext teacher = teacher();

        assertForbidden(() -> answerController.save(teacher, 1L, null));
        assertForbidden(() -> answerController.submit(teacher, 1L, null));
        assertForbidden(() -> answerController.comparison(teacher, 1L));

        verifyNoInteractions(answerService);
    }

    @Test
    @DisplayName("Controller 角色断言：兼任 ADMIN+TEACHER 账号以 ADMIN 进入时教学端点一律 1002")
    void adminActiveRoleDeniedDespiteGrantedTeacher() {
        // 账号授权集合含 TEACHER，但本次会话只激活 ADMIN（设计 8.1 单身份激活）
        AuthUserContext adminActive = ctx(1L, MULTI_ROLES, "ADMIN");

        assertForbidden(() -> sampleController.list(adminActive, 1, 20));
        assertForbidden(() -> exerciseController.list(adminActive, 1, 20));
        assertForbidden(() -> statController.stats(adminActive, 1L, 1L));

        verifyNoInteractions(sampleService, exerciseService, statService);
    }

    @Test
    @DisplayName("Controller 角色断言：练习列表/详情对 TEACHER/STUDENT 双角色放行，其余角色拒绝")
    void exerciseListAndDetailAllowBothRolesOnly() {
        assertForbidden(() -> exerciseController.list(ctx(1L, MULTI_ROLES, "ADMIN"), 1, 20));
        verifyNoInteractions(exerciseService);

        exerciseController.list(teacher(), 1, 20);
        verify(exerciseService).listExercises(4L, 1, 20);

        exerciseController.list(student(), 1, 20);
        verify(exerciseService).listExercisesForStudent(5L, 1, 20);
    }

    @Test
    @DisplayName("Controller 角色断言：未认证（上下文为 null）返回 1001")
    void anonymousRequestIsUnauthorized() {
        assertUnauthorized(() -> sampleController.list(null, 1, 20));
        assertUnauthorized(() -> sampleController.createFromFreeze(null, null));
        assertUnauthorized(() -> exerciseController.list(null, 1, 20));
        assertUnauthorized(() -> answerController.comparison(null, 1L));
        verifyNoInteractions(sampleService, exerciseService, answerService);
    }

    // ------------------------------------------------------------------ Service 层范围断言

    @Test
    @DisplayName("Service 范围断言：非 owner 教师访问他人样例详情/固化返回 1002")
    void sampleOwnerScope() {
        SampleMapper sampleMapper = mock(SampleMapper.class);
        FrozenSnapshotQueryService frozenSnapshotQueryService = mock(FrozenSnapshotQueryService.class);
        SampleService svc = new SampleService(sampleMapper, frozenSnapshotQueryService);

        // sampleId=1 归属教师 4；教师 9 访问应被拒
        when(sampleMapper.findSample(1L)).thenReturn(
                new SampleMapper.SampleRow(1, "样例", 4L, "A", null, "DRAFT", 1));

        assertThatThrownBy(() -> svc.getSample(1L, 9L))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo(1002));
        assertThatThrownBy(() -> svc.freezeSample(1L, 9L, "v1"))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo(1002));
    }

    @Test
    @DisplayName("Service 范围断言：教师仅可查看本人发布的练习，越权返回 1002")
    void exerciseTeacherScope() {
        ExerciseMapper exerciseMapper = mock(ExerciseMapper.class);
        SampleMapper sampleMapper = mock(SampleMapper.class);
        ExerciseService svc = new ExerciseService(
                exerciseMapper, sampleMapper,
                mock(com.xilitai.classes.mapper.ClassMapper.class),
                mock(com.xilitai.user.mapper.UserMapper.class));

        when(exerciseMapper.findExercise(1L)).thenReturn(new ExerciseMapper.ExerciseRow(
                1, 1, "练习", null, null, 1, "F1", 4L, null, "PUBLISHED", null));

        // 教师 9 查看教师 4 发布的练习 → 1002
        assertThatThrownBy(() -> svc.getExercise(1L, 9L, "TEACHER"))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo(1002));
    }

    @Test
    @DisplayName("Service 范围断言：学生访问未发布给本人的练习返回 1002")
    void answerStudentScope() {
        AnswerMapper answerMapper = mock(AnswerMapper.class);
        ExerciseMapper exerciseMapper = mock(ExerciseMapper.class);
        SampleMapper sampleMapper = mock(SampleMapper.class);
        AnswerService svc = new AnswerService(
                answerMapper, exerciseMapper, sampleMapper,
                mock(com.xilitai.teach.compare.CompareStrategy.class));

        when(exerciseMapper.findExercise(1L)).thenReturn(new ExerciseMapper.ExerciseRow(
                1, 1, "练习", null, null, 1, "F1", 4L, null, "PUBLISHED", null));
        when(exerciseMapper.countAccessibleTargetsForStudent(1L, 99L)).thenReturn(0L);

        assertThatThrownBy(() -> svc.submitAnswer(99L, 1L, null))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo(1002));
    }
}
