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
import com.xilitai.task.model.DocumentRecord;
import com.xilitai.task.model.Task;
import com.xilitai.task.vo.DocumentVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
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

    private Task activeTask() {
        Task task = draftTask();
        task.setStatus("ACTIVE");
        return task;
    }

    private DocumentRecord document(long docId, long taskId) {
        DocumentRecord doc = new DocumentRecord();
        doc.setDocId(docId);
        doc.setTaskId(taskId);
        return doc;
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

    @Test
    void syncFrozenStatusRejectsMissingDocument() {
        when(documentMapper.findById(404L)).thenReturn(null);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.syncFrozenStatusByDocument(404L));

        assertEquals(ErrorCode.DOCUMENT_NOT_FOUND, ex.getErrorCode());
        verifyNoInteractions(taskMapper);
    }

    @Test
    void syncFrozenStatusRejectsNonActiveTask() {
        when(documentMapper.findById(10L)).thenReturn(document(10L, 1L));
        when(taskMapper.findByIdForUpdate(1L)).thenReturn(draftTask());

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.syncFrozenStatusByDocument(10L));

        assertEquals(ErrorCode.TASK_STATUS_INVALID, ex.getErrorCode());
        verify(documentMapper, never()).listDocIdsForUpdate(1L);
        verify(taskMapper, never()).updateFrozenIfActive(1L);
    }

    @Test
    void syncFrozenStatusKeepsTaskActiveWhileDocumentsUnfrozen() {
        when(documentMapper.findById(10L)).thenReturn(document(10L, 1L));
        when(taskMapper.findByIdForUpdate(1L)).thenReturn(activeTask());
        when(documentMapper.listDocIdsForUpdate(1L)).thenReturn(List.of(10L, 20L));
        when(documentMapper.listFrozenDocIdsForUpdate(List.of(10L, 20L))).thenReturn(List.of(10L));

        assertFalse(service.syncFrozenStatusByDocument(10L));

        verify(taskMapper, never()).updateFrozenIfActive(1L);
    }

    @Test
    void syncFrozenStatusFreezesTaskWhenAllDocumentsHaveSnapshots() {
        when(documentMapper.findById(10L)).thenReturn(document(10L, 1L));
        when(taskMapper.findByIdForUpdate(1L)).thenReturn(activeTask());
        when(documentMapper.listDocIdsForUpdate(1L)).thenReturn(List.of(10L, 20L));
        when(documentMapper.listFrozenDocIdsForUpdate(List.of(10L, 20L))).thenReturn(List.of(10L, 20L));
        when(taskMapper.updateFrozenIfActive(1L)).thenReturn(1);

        assertTrue(service.syncFrozenStatusByDocument(10L));

        verify(taskMapper).updateFrozenIfActive(1L);
    }

    @Test
    void syncFrozenStatusIsIdempotentForFrozenTask() {
        Task task = activeTask();
        task.setStatus("FROZEN");
        when(documentMapper.findById(10L)).thenReturn(document(10L, 1L));
        when(taskMapper.findByIdForUpdate(1L)).thenReturn(task);

        assertFalse(service.syncFrozenStatusByDocument(10L));

        verify(documentMapper, never()).listDocIdsForUpdate(1L);
        verify(taskMapper, never()).updateFrozenIfActive(1L);
    }

    @Test
    void documentVoExposesSingleDocumentFreezeState() {
        DocumentRecord doc = document(10L, 1L);
        LocalDateTime frozenAt = LocalDateTime.of(2026, 12, 21, 10, 0);
        doc.setFrozen(true);
        doc.setFrozenAt(frozenAt);

        DocumentVO vo = DocumentVO.from(doc);

        assertTrue(vo.frozen());
        assertEquals(frozenAt, vo.frozenAt());

        doc.setFrozen(null);
        doc.setFrozenAt(null);
        DocumentVO unfrozen = DocumentVO.from(doc);
        assertFalse(unfrozen.frozen());
        assertEquals(null, unfrozen.frozenAt());
    }
}
