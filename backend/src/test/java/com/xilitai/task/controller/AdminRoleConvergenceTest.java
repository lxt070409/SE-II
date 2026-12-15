package com.xilitai.task.controller;

import com.xilitai.classes.controller.ClassController;
import com.xilitai.classes.service.ClassService;
import com.xilitai.common.security.AuthUserContext;
import com.xilitai.common.security.SecurityService;
import com.xilitai.common.web.BusinessException;
import com.xilitai.task.service.AssignmentService;
import com.xilitai.task.service.TaskService;
import com.xilitai.user.controller.UserController;
import com.xilitai.user.service.UserService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * A 域管理端角色断言的两通道一致性（M2 双通道收口）。
 *
 * <p>收口前：三个 Controller 各自用 {@code AuthContext.roles(request).contains("ADMIN")} 判定，
 * 而该属性在真实 JWT 通道下由 {@code JwtAuthInterceptor} 绑为「只含激活角色」、在 mock 通道下由
 * {@code MockTokenAuthFilter} 绑为「全部授权角色」——同一个兼任 ADMIN+ANNOTATOR 的账号，
 * 走 mock 能以 ANNOTATOR 身份通过管理端检查（越权），走真实 JWT 则被拒。</p>
 *
 * <p>收口后：一律走 D 域权限集中点 {@link SecurityService#requireRole}，按激活角色判定，
 * 两条通道结论相同。本类直接以 {@link AuthUserContext} 调用 Controller 方法，
 * 断言「激活角色不是 ADMIN 即 1002、是 ADMIN 即放行」在三处管理端同时成立。</p>
 */
@DisplayName("A 域管理端按激活角色断言（两通道一致）")
class AdminRoleConvergenceTest {

    /** 兼任账号：授权集合含 ADMIN，但本次会话只激活其中一个角色（设计 8.1）。 */
    private static final List<String> MULTI_ROLES = List.of("ADMIN", "ANNOTATOR");

    private final SecurityService securityService = new SecurityService();
    private final TaskService taskService = mock(TaskService.class);
    private final AssignmentService assignmentService = mock(AssignmentService.class);
    private final UserService userService = mock(UserService.class);
    private final ClassService classService = mock(ClassService.class);

    private final TaskController taskController =
            new TaskController(taskService, assignmentService, securityService);
    private final UserController userController = new UserController(userService, securityService);
    private final ClassController classController = new ClassController(classService, securityService);

    private static AuthUserContext context(String activeRole) {
        return new AuthUserContext(1L, MULTI_ROLES, activeRole);
    }

    private static void assertForbidden(org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOfSatisfying(BusinessException.class,
                ex -> assertThat(ex.getCode()).isEqualTo(1002));
    }

    @Test
    @DisplayName("兼任账号以 ANNOTATOR 进入时，任务域管理端一律 1002 且不触达 Service")
    void taskAdminEndpointsDenyNonAdminActiveRole() {
        AuthUserContext annotator = context("ANNOTATOR");

        assertForbidden(() -> taskController.list(null, null, null, 1, 20, annotator));
        assertForbidden(() -> taskController.get(9L, annotator));
        assertForbidden(() -> taskController.publish(9L, annotator));
        assertForbidden(() -> taskController.listAssignments(9L, null, annotator));

        verifyNoInteractions(taskService, assignmentService);
    }

    @Test
    @DisplayName("同一账号以 ADMIN 进入时放行，操作人取上下文 userId")
    void taskAdminEndpointsAllowAdminActiveRole() {
        taskController.list(null, null, null, 1, 20, context("ADMIN"));
        taskController.listMine(null, 1, 20, context("ADMIN"));

        verify(taskService).list(null, null, null, 1, 20);
        verify(taskService).listMine(1L, null, 1, 20);
    }

    @Test
    @DisplayName("仅需登录的端点不看激活角色：ANNOTATOR 也能读标签与我的任务")
    void authenticatedEndpointsIgnoreActiveRole() {
        AuthUserContext annotator = context("ANNOTATOR");

        assertThatCode(() -> taskController.getLabels(9L, annotator)).doesNotThrowAnyException();
        assertThatCode(() -> taskController.listMine(null, 1, 20, annotator)).doesNotThrowAnyException();

        verify(taskService).getLabels(9L);
        verify(taskService).listMine(1L, null, 1, 20);
    }

    @Test
    @DisplayName("用户域与班级域管理端同样按激活角色判定")
    void userAndClassAdminEndpointsFollowActiveRole() {
        AuthUserContext annotator = context("ANNOTATOR");

        assertForbidden(() -> userController.list(null, null, null, 1, 20, annotator));
        assertForbidden(() -> classController.list(null, null, 1, 20, annotator));
        verifyNoInteractions(userService, classService);

        userController.list(null, null, null, 1, 20, context("ADMIN"));
        classController.list(null, null, 1, 20, context("ADMIN"));
        verify(userService).list(null, null, null, 1, 20);
        verify(classService).list(null, null, 1, 20);
    }

    @Test
    @DisplayName("未认证（上下文为 null）时返回 1001，与原 AuthContext.requireUserId 口径一致")
    void anonymousRequestIsUnauthorized() {
        assertThatThrownBy(() -> taskController.listMine(null, 1, 20, null))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo(1001));
        assertThatThrownBy(() -> taskController.list(null, null, null, 1, 20, null))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo(1001));

        verifyNoInteractions(taskService);
    }
}
