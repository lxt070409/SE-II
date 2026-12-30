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
import com.xilitai.task.model.Assignment;
import com.xilitai.task.model.DocumentRecord;
import com.xilitai.task.model.LabelConfig;
import com.xilitai.task.model.Task;
import com.xilitai.task.vo.DocumentVO;
import com.xilitai.task.vo.ExtractVO;
import com.xilitai.task.vo.LabelConfigVO;
import com.xilitai.task.vo.TaskVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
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

    private Assignment assignment(long id, long assigneeId, String role) {
        Assignment assignment = new Assignment();
        assignment.setAssignmentId(id);
        assignment.setTaskId(1L);
        assignment.setDocId(10L);
        assignment.setAssigneeId(assigneeId);
        assignment.setAssignmentRole(role);
        assignment.setStatus("ACTIVE");
        return assignment;
    }

    private static String sha256(String value) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void createPersistsDefaultLabelsAndReturnsReloadedTask() {
        AtomicReference<Task> saved = new AtomicReference<>();
        doAnswer(inv -> {
            Task task = inv.getArgument(0);
            task.setTaskId(9L);
            saved.set(task);
            return 1;
        }).when(taskMapper).insert(any(Task.class));
        when(taskMapper.findById(9L)).thenAnswer(inv -> saved.get());

        TaskVO vo = service.create(new TaskRequests.Create(
                " 任务 ", "合同纠纷", "  ", "GUIDE-2026.1", null, null), 1L);

        assertEquals(9L, vo.taskId());
        assertEquals("任务", vo.title());
        assertEquals("DRAFT", vo.status());
        assertNull(vo.description());
        assertEquals(0, vo.documentCount());
        ArgumentCaptor<List<LabelConfig>> captor = ArgumentCaptor.forClass(List.class);
        verify(labelConfigMapper).batchInsert(captor.capture());
        assertEquals(16, captor.getValue().size());
        assertEquals("SF", captor.getValue().get(0).getCode());
        assertTrue(captor.getValue().stream().anyMatch(l -> "GM-L".equals(l.getCode())
                && "GM".equals(l.getParentCode()) && l.getLevel() == 2));
        assertTrue(captor.getValue().stream().anyMatch(l -> "SM-C".equals(l.getCode())
                && "SM".equals(l.getParentCode())));
        assertEquals("Non-O", captor.getValue().get(15).getCode());
    }

    @Test
    void createMapsDuplicateKeyToTaskNoFailure() {
        when(taskMapper.insert(any(Task.class))).thenThrow(new DuplicateKeyException("dup"));
        TaskRequests.Create req = new TaskRequests.Create("t", "c", null, "GUIDE-2026.1", null, null);

        BusinessException ex = assertThrows(BusinessException.class, () -> service.create(req, 1L));
        assertEquals(ErrorCode.TASK_NO_GENERATE_FAILED, ex.getErrorCode());
        verify(labelConfigMapper, never()).batchInsert(anyList());
    }

    @Test
    void updateRejectsNonDraftTask() {
        when(taskMapper.findById(1L)).thenReturn(activeTask());
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.update(1L, new TaskRequests.Update("t", null, null, null, null)));
        assertEquals(ErrorCode.TASK_STATUS_INVALID, ex.getErrorCode());
        verify(taskMapper, never()).update(any());
    }

    @Test
    void updateRejectsBlankTitle() {
        when(taskMapper.findById(1L)).thenReturn(draftTask());
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.update(1L, new TaskRequests.Update("  ", null, null, null, null)));
        assertEquals(ErrorCode.VALIDATION_ERROR, ex.getErrorCode());
        verify(taskMapper, never()).update(any());
    }

    @Test
    void updateRejectsInvalidMergedTimeRange() {
        when(taskMapper.findById(1L)).thenReturn(draftTask());
        TaskRequests.Update req = new TaskRequests.Update(null, null, null,
                LocalDateTime.of(2026, 12, 20, 0, 0), LocalDateTime.of(2026, 12, 19, 0, 0));
        BusinessException ex = assertThrows(BusinessException.class, () -> service.update(1L, req));
        assertEquals(ErrorCode.VALIDATION_ERROR, ex.getErrorCode());
        verify(taskMapper, never()).update(any());
    }

    @Test
    void updateTrimsFieldsAndPersists() {
        Task draft = draftTask();
        when(taskMapper.findById(1L)).thenReturn(draft);
        TaskRequests.Update req = new TaskRequests.Update(" 新标题 ", " 侵权 ", " 说明 ", null, null);

        TaskVO vo = service.update(1L, req);

        assertEquals("新标题", vo.title());
        assertEquals("侵权", vo.cause());
        assertEquals("说明", vo.description());
        verify(taskMapper).update(draft);
    }

    @Test
    void listRejectsUnknownStatus() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.list("UNKNOWN", null, null, 1, 20));
        assertEquals(ErrorCode.VALIDATION_ERROR, ex.getErrorCode());
        verifyNoInteractions(taskMapper);
    }

    @Test
    void listNormalizesPagingAndBlankFilters() {
        when(taskMapper.list("ACTIVE", null, null, 0, 100)).thenReturn(List.of(draftTask()));
        when(taskMapper.count("ACTIVE", null, null)).thenReturn(1L);

        var page = service.list(" ACTIVE ", " ", " ", 0, 500);

        assertEquals(1, page.page());
        assertEquals(100, page.size());
        assertEquals(1L, page.total());
        assertEquals(1, page.items().size());
    }

    @Test
    void listMineRejectsDraftStatus() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.listMine(2L, "DRAFT", 1, 20));
        assertEquals(ErrorCode.VALIDATION_ERROR, ex.getErrorCode());
        verifyNoInteractions(taskMapper);
    }

    @Test
    void listDocumentsRejectsUnknownExtractStatus() {
        when(taskMapper.findById(1L)).thenReturn(draftTask());
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.listDocuments(1L, "DONE", null, 1, 20));
        assertEquals(ErrorCode.VALIDATION_ERROR, ex.getErrorCode());
        verify(documentMapper, never()).listByTask(anyLong(), any(), any(), org.mockito.ArgumentMatchers.anyInt(),
                org.mockito.ArgumentMatchers.anyInt());
    }

    @Test
    void getExtractRejectsDocumentOutsideTask() {
        when(taskMapper.findById(1L)).thenReturn(draftTask());
        when(documentMapper.findByTaskAndId(1L, 99L)).thenReturn(null);
        BusinessException ex = assertThrows(BusinessException.class, () -> service.getExtract(1L, 99L));
        assertEquals(ErrorCode.DOCUMENT_NOT_FOUND, ex.getErrorCode());
    }

    @Test
    void confirmExtractRejectsInvalidRange() {
        when(taskMapper.findById(1L)).thenReturn(draftTask());
        DocumentRecord doc = document(10L, 1L);
        doc.setTextSnapshot("0123456789");
        when(documentMapper.findByTaskAndId(1L, 10L)).thenReturn(doc);
        TaskRequests.ExtractConfirm req = new TaskRequests.ExtractConfirm(5, 5, null, null);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.confirmExtract(1L, 10L, req, 1L));
        assertEquals(ErrorCode.EXTRACT_RANGE_INVALID, ex.getErrorCode());
        verify(documentMapper, never()).updateExtract(any());
    }

    @Test
    void confirmExtractRejectsBlankReplacementText() {
        when(taskMapper.findById(1L)).thenReturn(draftTask());
        DocumentRecord doc = document(10L, 1L);
        doc.setTextSnapshot("0123456789");
        when(documentMapper.findByTaskAndId(1L, 10L)).thenReturn(doc);
        TaskRequests.ExtractConfirm req = new TaskRequests.ExtractConfirm(0, 1, "   ", null);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.confirmExtract(1L, 10L, req, 1L));
        assertEquals(ErrorCode.EXTRACT_TEXT_EMPTY, ex.getErrorCode());
    }

    @Test
    void confirmExtractUpdatesRangeFingerprintAndStatus() throws Exception {
        when(taskMapper.findById(1L)).thenReturn(draftTask());
        DocumentRecord doc = document(10L, 1L);
        doc.setTextSnapshot("0123456789");
        doc.setExtractStatus("PARSED");
        when(documentMapper.findByTaskAndId(1L, 10L)).thenReturn(doc);

        ExtractVO vo = service.confirmExtract(1L, 10L,
                new TaskRequests.ExtractConfirm(1, 5, null, " "), 1L);

        assertEquals("CONFIRMED", vo.extractStatus());
        assertEquals(1, vo.charStart());
        assertEquals(5, vo.charEnd());
        assertEquals(1.0, vo.confidence());
        assertEquals(sha256("0123456789"), vo.textFingerprint());
        assertEquals("管理员已确认提取范围", vo.extractMessage());
        verify(documentMapper).updateExtract(doc);
    }

    @Test
    void importTextRejectsBlankText() {
        when(taskMapper.findById(1L)).thenReturn(draftTask());
        TaskRequests.ImportText req = new TaskRequests.ImportText("   ", null, null, null, null);
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.importText(1L, req, 1L));
        assertEquals(ErrorCode.EXTRACT_TEXT_EMPTY, ex.getErrorCode());
    }

    @Test
    void importTextRejectsDuplicateCaseVersion() {
        when(taskMapper.findById(1L)).thenReturn(draftTask());
        when(documentMapper.countByCaseVersion(1L, "案一", "V1")).thenReturn(1L);
        TaskRequests.ImportText req = new TaskRequests.ImportText("本院认为内容", " 案一 ", null, null, " ");

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.importText(1L, req, 1L));
        assertEquals(ErrorCode.DUPLICATE_DOCUMENT, ex.getErrorCode());
        verify(documentMapper, never()).insert(any());
    }

    @Test
    void importTextPersistsParsedCandidateAndDefaults() {
        when(taskMapper.findById(1L)).thenReturn(draftTask());
        when(documentMapper.countByCaseVersion(1L, "（2026）民初1号", "V1")).thenReturn(0L);
        AtomicReference<DocumentRecord> saved = new AtomicReference<>();
        doAnswer(inv -> {
            DocumentRecord doc = inv.getArgument(0);
            doc.setDocId(8L);
            saved.set(doc);
            return 1;
        }).when(documentMapper).insert(any(DocumentRecord.class));
        when(documentMapper.findById(8L)).thenAnswer(inv -> saved.get());
        String text = "案件基本情况。本院认为被告应当承担违约责任。";
        TaskRequests.ImportText req = new TaskRequests.ImportText(
                text, " （2026）民初1号 ", " 合同 ", "   ", " ");

        DocumentVO vo = service.importText(1L, req, 1L);

        assertEquals(8L, vo.docId());
        assertEquals("PASTE", vo.sourceFormat());
        assertEquals("PARSED", vo.extractStatus());
        assertEquals("合同", vo.cause());
        assertNull(vo.court());
        assertEquals("V1", vo.docVersion());
        assertEquals(0.98, vo.extractConfidence());
        assertEquals(text.charAt(text.indexOf("本院认为")), text.charAt(vo.charStart()));
        assertTrue(vo.charEnd() > vo.charStart());
        assertEquals((long) text.getBytes(StandardCharsets.UTF_8).length, saved.get().getFileSize());
        assertNull(saved.get().getRawFilePath());
    }

    @Test
    void importFileRejectsEmptyFile() {
        when(taskMapper.findById(1L)).thenReturn(draftTask());
        MultipartFile file = mock(MultipartFile.class);
        when(file.isEmpty()).thenReturn(true);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.importFile(1L, file, null, null, null, null, 1L));
        assertEquals(ErrorCode.DOCUMENT_PARSE_FAILED, ex.getErrorCode());
    }

    @Test
    void importFileRejectsOversizedFile() {
        when(taskMapper.findById(1L)).thenReturn(draftTask());
        MultipartFile file = mock(MultipartFile.class);
        when(file.isEmpty()).thenReturn(false);
        when(file.getSize()).thenReturn(20L * 1024 * 1024 + 1);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.importFile(1L, file, null, null, null, null, 1L));
        assertEquals(ErrorCode.FILE_TOO_LARGE, ex.getErrorCode());
    }

    @Test
    void importFileRejectsUnsupportedExtension() {
        when(taskMapper.findById(1L)).thenReturn(draftTask());
        MockMultipartFile file = new MockMultipartFile("file", "a.exe", null, new byte[]{1});

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.importFile(1L, file, null, null, null, null, 1L));
        assertEquals(ErrorCode.UNSUPPORTED_FILE_TYPE, ex.getErrorCode());
    }

    @Test
    void claimDocumentRejectsUnpublishedTask() {
        when(taskMapper.findById(1L)).thenReturn(draftTask());
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.claimDocument(1L, 10L, 2L));
        assertEquals(ErrorCode.TASK_STATUS_INVALID, ex.getErrorCode());
    }

    @Test
    void claimDocumentRejectsUnconfirmedExtract() {
        when(taskMapper.findById(1L)).thenReturn(activeTask());
        DocumentRecord doc = document(10L, 1L);
        doc.setExtractStatus("PARSED");
        when(documentMapper.findByTaskAndId(1L, 10L)).thenReturn(doc);
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.claimDocument(1L, 10L, 2L));
        assertEquals(ErrorCode.EXTRACT_NOT_CONFIRMED, ex.getErrorCode());
    }

    @Test
    void claimDocumentRejectsUnassignedUser() {
        when(taskMapper.findById(1L)).thenReturn(activeTask());
        DocumentRecord doc = document(10L, 1L);
        doc.setExtractStatus("CONFIRMED");
        when(documentMapper.findByTaskAndId(1L, 10L)).thenReturn(doc);
        when(assignmentMapper.findByDocAndAssignee(10L, 2L, "ANNOTATOR")).thenReturn(null);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.claimDocument(1L, 10L, 2L));
        assertEquals(ErrorCode.FORBIDDEN, ex.getErrorCode());
    }

    @Test
    void claimDocumentReturnsDocumentForActiveAssignment() {
        when(taskMapper.findById(1L)).thenReturn(activeTask());
        DocumentRecord doc = document(10L, 1L);
        doc.setExtractStatus("CONFIRMED");
        when(documentMapper.findByTaskAndId(1L, 10L)).thenReturn(doc);
        when(assignmentMapper.findByDocAndAssignee(10L, 2L, "ANNOTATOR"))
                .thenReturn(assignment(11L, 2L, "ANNOTATOR"));

        DocumentVO vo = service.claimDocument(1L, 10L, 2L);

        assertEquals(10L, vo.docId());
        assertEquals("CONFIRMED", vo.extractStatus());
    }

    @Test
    void getLabelsIsFrozenWhenAnyLabelHasFrozenAt() {
        when(taskMapper.findById(1L)).thenReturn(draftTask());
        LabelConfig frozenLabel = new LabelConfig();
        frozenLabel.setCode("SF");
        frozenLabel.setDisplayName("个别事实判断");
        frozenLabel.setLevel(1);
        frozenLabel.setCategory("PROPOSITION");
        frozenLabel.setFrozenAt(LocalDateTime.of(2026, 12, 20, 1, 0));
        when(labelConfigMapper.listByTask(1L)).thenReturn(List.of(frozenLabel));

        LabelConfigVO vo = service.getLabels(1L);

        assertTrue(vo.frozen());
        assertEquals(1, vo.labels().size());
    }

    @Test
    void setLabelsAcceptsValidHierarchyAndPersistsNormalizedItems() {
        when(taskMapper.findById(1L)).thenReturn(draftTask());
        when(labelConfigMapper.listByTask(1L)).thenReturn(List.of());
        TaskRequests.LabelRequest req = new TaskRequests.LabelRequest(" GUIDE-2026.1 ", List.of(
                new TaskRequests.LabelItem("SF", " 个别事实 ", 1, null, "proposition", null),
                new TaskRequests.LabelItem("GM", "形式理由", 1, null, "PROPOSITION", null),
                new TaskRequests.LabelItem("GM-L", "法律条文", 2, "GM", "PROPOSITION", 5),
                new TaskRequests.LabelItem("SM", "实质理由", 1, null, "PROPOSITION", null),
                new TaskRequests.LabelItem("SM-C", "合同及合同解释", 2, "SM", "PROPOSITION", null)));

        LabelConfigVO vo = service.setLabels(1L, req);

        assertFalse(vo.frozen());
        verify(labelConfigMapper).deleteByTask(1L);
        verify(taskMapper).updateGuideVersion(1L, "GUIDE-2026.1");
        ArgumentCaptor<List<LabelConfig>> captor = ArgumentCaptor.forClass(List.class);
        verify(labelConfigMapper).batchInsert(captor.capture());
        List<LabelConfig> saved = captor.getValue();
        assertEquals(List.of("SF", "GM", "GM-L", "SM", "SM-C"),
                saved.stream().map(LabelConfig::getCode).toList());
        assertEquals("个别事实", saved.get(0).getDisplayName());
        assertEquals("PROPOSITION", saved.get(0).getCategory());
        assertEquals(20, saved.get(1).getSortNo());
        assertEquals(5, saved.get(2).getSortNo());
        assertEquals(30, saved.get(3).getSortNo());
        assertEquals(40, saved.get(4).getSortNo());
        assertEquals("GM", saved.get(2).getParentCode());
    }

    @Test
    void setLabelsRejectsSmWithUnauthorizedChild() {
        when(taskMapper.findById(1L)).thenReturn(draftTask());
        TaskRequests.LabelRequest req = new TaskRequests.LabelRequest("GUIDE-2026.1", List.of(
                item("SM", 1, null, "PROPOSITION"), item("SM-X", 2, "SM", "PROPOSITION")));

        BusinessException ex = assertThrows(BusinessException.class, () -> service.setLabels(1L, req));
        assertEquals(ErrorCode.LABEL_CONFIG_INVALID, ex.getErrorCode());
    }

    @Test
    void setLabelsRejectsDuplicateCode() {
        when(taskMapper.findById(1L)).thenReturn(draftTask());
        TaskRequests.LabelRequest req = new TaskRequests.LabelRequest("GUIDE-2026.1", List.of(
                item("SF", 1, null, "PROPOSITION"), item("SF", 1, null, "PROPOSITION")));

        BusinessException ex = assertThrows(BusinessException.class, () -> service.setLabels(1L, req));
        assertEquals(ErrorCode.LABEL_CONFIG_INVALID, ex.getErrorCode());
    }

    @Test
    void publishRequiresEnoughAssignedAnnotatorsAndOneAdjudicator() {
        when(taskMapper.findById(1L)).thenReturn(draftTask());
        DocumentRecord doc = document(10L, 1L);
        doc.setExtractStatus("CONFIRMED");
        when(documentMapper.listAllByTask(1L)).thenReturn(List.of(doc));
        when(assignmentMapper.listActiveByDoc(10L)).thenReturn(List.of(assignment(11L, 2L, "ANNOTATOR"),
                assignment(12L, 3L, "ADJUDICATOR")));

        BusinessException ex = assertThrows(BusinessException.class, () -> service.publish(1L, 1L));
        assertEquals(ErrorCode.TASK_CONFIG_INCOMPLETE, ex.getErrorCode());
    }

    @Test
    void publishRequiresConfiguredLabels() {
        when(taskMapper.findById(1L)).thenReturn(draftTask());
        DocumentRecord doc = document(10L, 1L);
        doc.setExtractStatus("CONFIRMED");
        when(documentMapper.listAllByTask(1L)).thenReturn(List.of(doc));
        when(assignmentMapper.listActiveByDoc(10L)).thenReturn(List.of(
                assignment(11L, 2L, "ANNOTATOR"), assignment(12L, 6L, "ANNOTATOR"),
                assignment(13L, 3L, "ADJUDICATOR")));
        when(labelConfigMapper.listByTask(1L)).thenReturn(List.of());

        BusinessException ex = assertThrows(BusinessException.class, () -> service.publish(1L, 1L));
        assertEquals(ErrorCode.TASK_CONFIG_INCOMPLETE, ex.getErrorCode());
    }

    @Test
    void publishGeneratesTaskNoFreezesLabelsAndReturnsActiveTask() {
        Task draft = draftTask();
        AtomicReference<Task> state = new AtomicReference<>(draft);
        when(taskMapper.findById(1L)).thenAnswer(inv -> state.get());
        DocumentRecord doc = document(10L, 1L);
        doc.setExtractStatus("CONFIRMED");
        when(documentMapper.listAllByTask(1L)).thenReturn(List.of(doc));
        when(assignmentMapper.listActiveByDoc(10L)).thenReturn(List.of(
                assignment(11L, 2L, "ANNOTATOR"), assignment(12L, 6L, "ANNOTATOR"),
                assignment(13L, 3L, "ADJUDICATOR")));
        LabelConfig gm = new LabelConfig();
        gm.setTaskId(1L);
        gm.setCode("GM");
        gm.setDisplayName("形式理由");
        gm.setLevel(1);
        gm.setCategory("PROPOSITION");
        gm.setSortNo(10);
        LabelConfig gmL = new LabelConfig();
        gmL.setTaskId(1L);
        gmL.setCode("GM-L");
        gmL.setDisplayName("法律条文");
        gmL.setLevel(2);
        gmL.setParentCode("GM");
        gmL.setCategory("PROPOSITION");
        gmL.setSortNo(20);
        when(labelConfigMapper.listByTask(1L)).thenReturn(List.of(gm, gmL));
        when(taskMapper.selectLatestTaskNo(anyString())).thenReturn("TASK-20261230-05");
        doAnswer(inv -> {
            Task task = inv.getArgument(0);
            state.set(task);
            return 1;
        }).when(taskMapper).updatePublished(any(Task.class));

        TaskVO vo = service.publish(1L, 1L);

        assertEquals("ACTIVE", vo.status());
        String today = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"));
        assertEquals("TASK-" + today + "-06", vo.taskNo());
        assertTrue(draft.getLabelSnapshot().contains("GM-L"));
        assertTrue(draft.getLabelSnapshot().contains("GUIDE-2026.1"));
        verify(labelConfigMapper).freezeByTask(1L);
    }

    @Test
    void setLabelsRejectsMissingParentReference() {
        when(taskMapper.findById(1L)).thenReturn(draftTask());
        TaskRequests.LabelRequest req = new TaskRequests.LabelRequest("GUIDE-2026.1", List.of(
                item("GM-L", 2, "GM", "PROPOSITION")));

        BusinessException ex = assertThrows(BusinessException.class, () -> service.setLabels(1L, req));
        assertEquals(ErrorCode.LABEL_CONFIG_INVALID, ex.getErrorCode());
    }

    @Test
    void publishRejectsWhenAnnotatorAlsoAdjudicator() {
        when(taskMapper.findById(1L)).thenReturn(draftTask());
        DocumentRecord doc = document(10L, 1L);
        doc.setExtractStatus("CONFIRMED");
        when(documentMapper.listAllByTask(1L)).thenReturn(List.of(doc));
        when(assignmentMapper.listActiveByDoc(10L)).thenReturn(List.of(
                assignment(11L, 2L, "ANNOTATOR"), assignment(12L, 3L, "ANNOTATOR"),
                assignment(13L, 3L, "ADJUDICATOR")));

        BusinessException ex = assertThrows(BusinessException.class, () -> service.publish(1L, 1L));
        assertEquals(ErrorCode.TASK_CONFIG_INCOMPLETE, ex.getErrorCode());
    }
}