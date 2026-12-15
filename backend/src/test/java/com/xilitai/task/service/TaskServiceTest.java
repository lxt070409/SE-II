package com.xilitai.task.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xilitai.common.web.BusinessException;
import com.xilitai.common.web.ErrorCode;
import com.xilitai.parse.ParserFactory;
import com.xilitai.task.dto.TaskRequests;
import com.xilitai.task.mapper.AssignmentMapper;
import com.xilitai.task.mapper.DocumentMapper;
import com.xilitai.task.mapper.GuideMapper;
import com.xilitai.task.mapper.LabelConfigMapper;
import com.xilitai.task.mapper.TaskMapper;
import com.xilitai.task.model.Task;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TaskServiceTest {

    private TaskMapper taskMapper;
    private DocumentMapper documentMapper;
    private LabelConfigMapper labelConfigMapper;
    private AssignmentMapper assignmentMapper;
    private GuideMapper guideMapper;
    private TaskService service;

    @BeforeEach
    void setUp() {
        taskMapper = mock(TaskMapper.class);
        documentMapper = mock(DocumentMapper.class);
        labelConfigMapper = mock(LabelConfigMapper.class);
        assignmentMapper = mock(AssignmentMapper.class);
        guideMapper = mock(GuideMapper.class);
        // res_guide 登记校验默认放行；专项用例改为 0 验证拦截
        when(guideMapper.countByVersion(anyString())).thenReturn(1);
        service = new TaskService(taskMapper, documentMapper, labelConfigMapper, assignmentMapper,
                guideMapper, new ParserFactory(List.of()), new ObjectMapper(), 20L * 1024 * 1024, "./data/uploads");
    }

    private Task draftTask() {
        Task task = new Task();
        task.setTaskId(1L);
        task.setTitle("任务");
        task.setCause("合同纠纷");
        task.setStatus("DRAFT");
        task.setGuideVersion("GUIDE-2026.1");
        return task;
    }

    private TaskRequests.LabelItem item(String code, int level, String parent, String category) {
        return new TaskRequests.LabelItem(code, code, level, parent, category, null);
    }

    @Test
    void createRejectsUnregisteredGuideVersion() {
        when(guideMapper.countByVersion("GUIDE-NOT-SEEDED")).thenReturn(0);
        TaskRequests.Create req = new TaskRequests.Create("t", "c", null, "GUIDE-NOT-SEEDED",
                null, null);
        BusinessException ex = assertThrows(BusinessException.class, () -> service.create(req, 1L));
        assertEquals(ErrorCode.TASK_CONFIG_INCOMPLETE, ex.getErrorCode());
        verifyNoInteractions(taskMapper);
    }

    @Test
    void setLabelsRejectsUnregisteredGuideVersion() {
        when(taskMapper.findById(1L)).thenReturn(draftTask());
        when(guideMapper.countByVersion("GUIDE-NOT-SEEDED")).thenReturn(0);
        TaskRequests.LabelRequest req = new TaskRequests.LabelRequest("GUIDE-NOT-SEEDED",
                List.of(item("SF", 1, null, "PROPOSITION")));
        BusinessException ex = assertThrows(BusinessException.class, () -> service.setLabels(1L, req));
        // 未登记属任务配置不完整（2003）；格式不合法才是 2007
        assertEquals(ErrorCode.TASK_CONFIG_INCOMPLETE, ex.getErrorCode());
        verifyNoInteractions(labelConfigMapper);
        verify(taskMapper, never()).updateGuideVersion(1L, "GUIDE-NOT-SEEDED");
    }

    @Test
    void setLabelsRejectsInvalidPropositionCode() {
        when(taskMapper.findById(1L)).thenReturn(draftTask());
        TaskRequests.LabelRequest req = new TaskRequests.LabelRequest("GUIDE-2026.1",
                List.of(item("XX", 1, null, "PROPOSITION")));

        BusinessException ex = assertThrows(BusinessException.class, () -> service.setLabels(1L, req));
        assertEquals(ErrorCode.LABEL_CONFIG_INVALID, ex.getErrorCode());
        verifyNoInteractions(labelConfigMapper);
    }

    @Test
    void setLabelsRejectsGmWithoutSecondLevel() {
        when(taskMapper.findById(1L)).thenReturn(draftTask());
        TaskRequests.LabelRequest req = new TaskRequests.LabelRequest("GUIDE-2026.1",
                List.of(item("SF", 1, null, "PROPOSITION"), item("GM", 1, null, "PROPOSITION")));

        BusinessException ex = assertThrows(BusinessException.class, () -> service.setLabels(1L, req));
        assertEquals(ErrorCode.LABEL_CONFIG_INVALID, ex.getErrorCode());
    }

    @Test
    void setLabelsRejectsNonPropositionUnderPropositionCategory() {
        when(taskMapper.findById(1L)).thenReturn(draftTask());
        TaskRequests.LabelRequest req = new TaskRequests.LabelRequest("GUIDE-2026.1",
                List.of(item("IS", 1, null, "PROPOSITION")));

        BusinessException ex = assertThrows(BusinessException.class, () -> service.setLabels(1L, req));
        assertEquals(ErrorCode.LABEL_CONFIG_INVALID, ex.getErrorCode());
    }

    @Test
    void setLabelsRejectsFrozenTask() {
        Task task = draftTask();
        task.setStatus("ACTIVE");
        when(taskMapper.findById(1L)).thenReturn(task);

        TaskRequests.LabelRequest req = new TaskRequests.LabelRequest("GUIDE-2026.1",
                List.of(item("SF", 1, null, "PROPOSITION")));
        BusinessException ex = assertThrows(BusinessException.class, () -> service.setLabels(1L, req));
        assertEquals(ErrorCode.LABEL_CONFIG_FROZEN, ex.getErrorCode());
    }

    @Test
    void publishRequiresConfirmedDocuments() {
        when(taskMapper.findById(1L)).thenReturn(draftTask());
        when(documentMapper.listAllByTask(1L)).thenReturn(List.of());

        BusinessException ex = assertThrows(BusinessException.class, () -> service.publish(1L, 9L));
        assertEquals(ErrorCode.TASK_CONFIG_INCOMPLETE, ex.getErrorCode());
    }

    @Test
    void createRejectsInvalidTimeRange() {
        TaskRequests.Create req = new TaskRequests.Create("t", "c", null, "GUIDE-2026.1",
                java.time.LocalDateTime.of(2026, 12, 20, 0, 0),
                java.time.LocalDateTime.of(2026, 12, 19, 0, 0));

        BusinessException ex = assertThrows(BusinessException.class, () -> service.create(req, 1L));
        assertEquals(ErrorCode.VALIDATION_ERROR, ex.getErrorCode());
        verifyNoInteractions(taskMapper);
    }
}
