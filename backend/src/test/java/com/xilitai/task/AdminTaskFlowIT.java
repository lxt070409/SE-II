package com.xilitai.task;

import com.xilitai.classes.dto.ClassRequests;
import com.xilitai.classes.service.ClassService;
import com.xilitai.classes.vo.ClassMemberVO;
import com.xilitai.classes.vo.ClassVO;
import com.xilitai.common.web.BusinessException;
import com.xilitai.common.web.ErrorCode;
import com.xilitai.common.web.PageVO;
import com.xilitai.task.dto.TaskRequests;
import com.xilitai.task.service.AssignmentService;
import com.xilitai.task.service.TaskService;
import com.xilitai.task.vo.AssignmentVO;
import com.xilitai.task.vo.DocumentVO;
import com.xilitai.task.vo.ExtractVO;
import com.xilitai.task.vo.LabelConfigVO;
import com.xilitai.task.vo.TaskVO;
import com.xilitai.user.dto.UserRequests;
import com.xilitai.user.service.UserService;
import com.xilitai.user.vo.UserVO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** A 侧管理端 UC-01～06 的真库服务层验收（M5）。 */
@SpringBootTest
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "XILITAI_DB_IT", matches = "1")
@TestPropertySource(properties = "spring.main.banner-mode=off")
@Transactional
@DisplayName("A 管理端 UC-01～06 真库验收")
class AdminTaskFlowIT {

    @Autowired
    private TaskService taskService;

    @Autowired
    private AssignmentService assignmentService;

    @Autowired
    private UserService userService;

    @Autowired
    private ClassService classService;

    private static void assertCode(Runnable action, ErrorCode expected) {
        assertThatThrownBy(action::run)
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(expected);
    }

    @Test
    @DisplayName("UC-01～04、06：建任务→导入确认→标签→分配→发布→领取")
    void adminTaskLifecycleFromDraftToClaim() {
        LocalDateTime now = LocalDateTime.now();
        TaskVO draft = taskService.create(new TaskRequests.Create(
                "M5 真库验收任务", "买卖合同纠纷", "M5 验收",
                "GUIDE-2026.1", now.plusDays(1), now.plusDays(30)), 1L);
        assertThat(draft.status()).isEqualTo("DRAFT");
        assertThat(draft.taskNo()).isNull();
        Long taskId = draft.taskId();

        LabelConfigVO initial = taskService.getLabels(taskId);
        assertThat(initial.labels()).hasSize(16);
        assertThat(initial.frozen()).isFalse();
        List<TaskRequests.LabelItem> items = initial.labels().stream()
                .map(l -> new TaskRequests.LabelItem(l.code(), l.displayName(), l.level(),
                        l.parentCode(), l.category(), l.sortNo()))
                .toList();
        LabelConfigVO saved = taskService.setLabels(taskId,
                new TaskRequests.LabelRequest("GUIDE-2026.1", items));
        assertThat(saved.labels()).hasSize(16);
        assertThat(saved.labels()).extracting(LabelConfigVO.LabelItemVO::code)
                .contains("SM-C", "GM", "Non-O");

        String text = "本院认为，被告未按约交付货物，应承担违约责任。";
        DocumentVO imported = taskService.importText(taskId,
                new TaskRequests.ImportText(text, "(2026)M5民初001号", null, "测试法院", "V1"), 1L);
        assertThat(imported.extractStatus()).isEqualTo("PARSED");
        assertThat(imported.sourceFormat()).isEqualTo("PASTE");
        assertThat(imported.extractConfidence()).isEqualTo(0.98);

        ExtractVO confirmed = taskService.confirmExtract(taskId, imported.docId(),
                new TaskRequests.ExtractConfirm(0, text.length(), null, null), 1L);
        assertThat(confirmed.extractStatus()).isEqualTo("CONFIRMED");
        assertThat(confirmed.textFingerprint()).hasSize(64);

        assertCode(() -> taskService.claimDocument(taskId, imported.docId(), 2L),
                ErrorCode.TASK_STATUS_INVALID);

        AssignmentVO.Batch assigned = assignmentService.assign(taskId,
                new TaskRequests.AssignmentBatch(List.of(new TaskRequests.AssignmentItem(
                        imported.docId(), List.of(2L, 6L), 3L))), 1L);
        assertThat(assigned.createdCount()).isEqualTo(3);
        assertThat(assigned.assignments()).hasSize(3);

        TaskVO published = taskService.publish(taskId, 1L);
        assertThat(published.status()).isEqualTo("ACTIVE");
        assertThat(published.taskNo()).matches("TASK-\\d{8}-\\d{2}");

        DocumentVO claimed = taskService.claimDocument(taskId, imported.docId(), 2L);
        assertThat(claimed.docId()).isEqualTo(imported.docId());
        assertThat(claimed.frozen()).isFalse();

        assertCode(() -> taskService.claimDocument(taskId, imported.docId(), 1L),
                ErrorCode.FORBIDDEN);
        assertCode(() -> taskService.setLabels(taskId,
                new TaskRequests.LabelRequest("GUIDE-2026.1", items)),
                ErrorCode.LABEL_CONFIG_FROZEN);
        assertThat(taskService.getLabels(taskId).frozen()).isTrue();

        PageVO<TaskVO> mine = taskService.listMine(2L, null, 1, 20);
        assertThat(mine.items()).extracting(TaskVO::taskId).contains(taskId);
        PageVO<DocumentVO> myDocs = taskService.listMyDocuments(2L, taskId, 1, 20);
        assertThat(myDocs.items()).extracting(DocumentVO::docId).containsExactly(imported.docId());
    }

    @Test
    @DisplayName("UC-05：创建学生、停用、建班、加入成员与退出")
    void userAndClassMaintenance() {
        String suffix = Long.toString(System.nanoTime());
        UserVO student = userService.create(new UserRequests.Create(
                "m5stu" + suffix, "M5 学生", "S", List.of("STUDENT"), "Passw0rd!"));
        assertThat(student.status()).isEqualTo("ACTIVE");
        assertThat(student.roles()).containsExactly("STUDENT");

        ClassVO created = classService.create(new ClassRequests.Create(
                "M5 班级 " + suffix, 4L, "2026-2027-1", "M5 真库验收"));
        assertThat(created.teacherId()).isEqualTo(4L);

        PageVO<ClassMemberVO> members = classService.addMembers(created.classId(),
                new ClassRequests.MemberAdd(List.of(student.userId())));
        assertThat(members.total()).isEqualTo(1);
        assertThat(members.items().get(0).status()).isEqualTo("ACTIVE");

        ClassMemberVO left = classService.updateMemberStatus(created.classId(), student.userId(),
                new ClassRequests.MemberStatus("LEFT"));
        assertThat(left.status()).isEqualTo("LEFT");
        assertThat(left.leftAt()).isNotNull();

        UserVO disabled = userService.updateStatus(student.userId(),
                new UserRequests.Status("DISABLED", "M5 真库验收"), 1L);
        assertThat(disabled.status()).isEqualTo("DISABLED");
    }
}