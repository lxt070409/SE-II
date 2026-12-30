package com.xilitai.task.service;

import com.xilitai.common.web.BusinessException;
import com.xilitai.common.web.ErrorCode;
import com.xilitai.task.dto.TaskRequests;
import com.xilitai.task.mapper.AssignmentMapper;
import com.xilitai.task.mapper.DocumentMapper;
import com.xilitai.task.mapper.TaskMapper;
import com.xilitai.task.model.Assignment;
import com.xilitai.task.model.DocumentRecord;
import com.xilitai.task.model.Task;
import com.xilitai.task.vo.AssignmentVO;
import com.xilitai.user.mapper.UserMapper;
import com.xilitai.user.model.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** 分配域鉴权与草稿期分配维护（UC-04）单元测试。 */
class AssignmentServiceTest {

    private AssignmentMapper assignmentMapper;
    private DocumentMapper documentMapper;
    private TaskMapper taskMapper;
    private UserMapper userMapper;
    private AssignmentService service;

    @BeforeEach
    void setUp() {
        assignmentMapper = mock(AssignmentMapper.class);
        documentMapper = mock(DocumentMapper.class);
        taskMapper = mock(TaskMapper.class);
        userMapper = mock(UserMapper.class);
        service = new AssignmentService(assignmentMapper, documentMapper, taskMapper, userMapper);
    }

    private Task task(String status) {
        Task task = new Task();
        task.setTaskId(1L);
        task.setStatus(status);
        task.setGuideVersion("GUIDE-2026.1");
        return task;
    }

    private DocumentRecord doc(String extractStatus) {
        DocumentRecord doc = new DocumentRecord();
        doc.setDocId(1L);
        doc.setTaskId(1L);
        doc.setExtractStatus(extractStatus);
        return doc;
    }

    private Assignment assignment(String status) {
        return assignmentOf(7L, 2L, "ANNOTATOR", status);
    }

    private Assignment assignmentOf(long id, long assigneeId, String role, String status) {
        Assignment assignment = new Assignment();
        assignment.setAssignmentId(id);
        assignment.setTaskId(1L);
        assignment.setDocId(1L);
        assignment.setAssigneeId(assigneeId);
        assignment.setAssignmentRole(role);
        assignment.setStatus(status);
        return assignment;
    }

    private AssignmentVO.AnnotationDocument annotationDoc(Long taskId, long docId, Long assignmentId) {
        return new AssignmentVO.AnnotationDocument(taskId, docId, assignmentId, "ACTIVE",
                "GUIDE-2026.1", null, "V1", "text", 0, 4);
    }

    private void stubUser(long id, String role) {
        User user = new User();
        user.setUserId(id);
        user.setStatus("ACTIVE");
        when(userMapper.findById(id)).thenReturn(user);
        when(userMapper.countActiveRole(id, role)).thenReturn(1L);
    }

    private TaskRequests.AssignmentItem item(long docId, long adjudicatorId, Long... annotators) {
        return new TaskRequests.AssignmentItem(docId, Arrays.asList(annotators), adjudicatorId);
    }

    private TaskRequests.AssignmentBatch batch(TaskRequests.AssignmentItem... items) {
        return new TaskRequests.AssignmentBatch(Arrays.asList(items));
    }

    // ---- requireActiveAssignment ----

    @Test
    void returnsActiveAssignment() {
        Assignment active = assignment("ACTIVE");
        when(taskMapper.findById(1L)).thenReturn(task("ACTIVE"));
        when(documentMapper.findByTaskAndId(1L, 1L)).thenReturn(doc("CONFIRMED"));
        when(assignmentMapper.findByDocAndAssignee(1L, 2L, "ANNOTATOR")).thenReturn(active);
        assertSame(active, service.requireActiveAssignment(1L, 1L, 2L, "ANNOTATOR"));
    }

    @Test
    void rejectsUnknownAssignmentRoleBeforeTouchingMappers() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.requireActiveAssignment(1L, 1L, 2L, "OBSERVER"));
        assertEquals(ErrorCode.ASSIGNMENT_INVALID, ex.getErrorCode());
        verifyNoInteractions(taskMapper, documentMapper, assignmentMapper);
    }

    @Test
    void rejectsTaskNotFound() {
        when(taskMapper.findById(1L)).thenReturn(null);
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.requireActiveAssignment(1L, 1L, 2L, "ANNOTATOR"));
        assertEquals(ErrorCode.TASK_NOT_FOUND, ex.getErrorCode());
    }

    @Test
    void rejectsUnpublishedTask() {
        when(taskMapper.findById(1L)).thenReturn(task("DRAFT"));
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.requireActiveAssignment(1L, 1L, 2L, "ANNOTATOR"));
        assertEquals(ErrorCode.TASK_STATUS_INVALID, ex.getErrorCode());
    }

    @Test
    void rejectsDocumentOutsideTask() {
        when(taskMapper.findById(1L)).thenReturn(task("ACTIVE"));
        when(documentMapper.findByTaskAndId(1L, 9L)).thenReturn(null);
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.requireActiveAssignment(1L, 9L, 2L, "ANNOTATOR"));
        assertEquals(ErrorCode.DOCUMENT_NOT_FOUND, ex.getErrorCode());
    }

    @Test
    void rejectsUnconfirmedExtract() {
        when(taskMapper.findById(1L)).thenReturn(task("ACTIVE"));
        when(documentMapper.findByTaskAndId(1L, 1L)).thenReturn(doc("PENDING"));
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.requireActiveAssignment(1L, 1L, 2L, "ANNOTATOR"));
        assertEquals(ErrorCode.EXTRACT_NOT_CONFIRMED, ex.getErrorCode());
    }

    @Test
    void treatsMissingOrRevokedAssignmentAsForbidden() {
        when(taskMapper.findById(1L)).thenReturn(task("ACTIVE"));
        when(documentMapper.findByTaskAndId(1L, 1L)).thenReturn(doc("CONFIRMED"));
        when(assignmentMapper.findByDocAndAssignee(1L, 2L, "ANNOTATOR")).thenReturn(null);
        BusinessException missing = assertThrows(BusinessException.class,
                () -> service.requireActiveAssignment(1L, 1L, 2L, "ANNOTATOR"));
        assertEquals(ErrorCode.FORBIDDEN, missing.getErrorCode());

        when(assignmentMapper.findByDocAndAssignee(1L, 2L, "ANNOTATOR")).thenReturn(assignment("REVOKED"));
        BusinessException revoked = assertThrows(BusinessException.class,
                () -> service.requireActiveAssignment(1L, 1L, 2L, "ANNOTATOR"));
        assertEquals(ErrorCode.FORBIDDEN, revoked.getErrorCode());
    }

    @Test
    void rejectsAnonymousCaller() {
        when(taskMapper.findById(1L)).thenReturn(task("ACTIVE"));
        when(documentMapper.findByTaskAndId(1L, 1L)).thenReturn(doc("CONFIRMED"));
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.requireActiveAssignment(1L, 1L, null, "ANNOTATOR"));
        assertEquals(ErrorCode.UNAUTHORIZED, ex.getErrorCode());
    }

    // ---- requireAnnotationDocument ----

    @Test
    void annotationDocumentRejectsMissingView() {
        when(assignmentMapper.findAnnotationDocument(1L, 2L, "ANNOTATOR", false)).thenReturn(null);
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.requireAnnotationDocument(1L, 1L, 2L, "ANNOTATOR", false));
        assertEquals(ErrorCode.DOCUMENT_NOT_FOUND, ex.getErrorCode());
    }

    @Test
    void adjudicatorWritingLocksDocumentFirst() {
        when(assignmentMapper.lockDocument(1L)).thenReturn(null);
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.requireAnnotationDocument(1L, 1L, 2L, "ADJUDICATOR", true));
        assertEquals(ErrorCode.DOCUMENT_NOT_FOUND, ex.getErrorCode());
        verify(assignmentMapper, never()).findAnnotationDocument(anyLong(), anyLong(), anyString(), any(Boolean.class));
    }

    @Test
    void annotationDocumentRejectsAssignmentMismatch() {
        when(assignmentMapper.findAnnotationDocument(1L, 2L, "ANNOTATOR", false))
                .thenReturn(annotationDoc(1L, 1L, 99L));
        when(taskMapper.findById(1L)).thenReturn(task("ACTIVE"));
        when(documentMapper.findByTaskAndId(1L, 1L)).thenReturn(doc("CONFIRMED"));
        when(assignmentMapper.findByDocAndAssignee(1L, 2L, "ANNOTATOR")).thenReturn(assignment("ACTIVE"));
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.requireAnnotationDocument(1L, 1L, 2L, "ANNOTATOR", false));
        assertEquals(ErrorCode.FORBIDDEN, ex.getErrorCode());
    }

    @Test
    void annotationDocumentReturnsMatchingAssignmentAndDerivesTaskId() {
        AssignmentVO.AnnotationDocument doc = annotationDoc(1L, 1L, 7L);
        when(assignmentMapper.findAnnotationDocument(1L, 2L, "ANNOTATOR", false)).thenReturn(doc);
        when(taskMapper.findById(1L)).thenReturn(task("ACTIVE"));
        when(documentMapper.findByTaskAndId(1L, 1L)).thenReturn(doc("CONFIRMED"));
        when(assignmentMapper.findByDocAndAssignee(1L, 2L, "ANNOTATOR")).thenReturn(assignment("ACTIVE"));
        assertSame(doc, service.requireAnnotationDocument(null, 1L, 2L, "ANNOTATOR", false));
    }

    @Test
    void adjudicatorWritingPassesWhenLockAndAssignmentMatch() {
        AssignmentVO.AnnotationDocument doc = annotationDoc(1L, 1L, 7L);
        when(assignmentMapper.lockDocument(1L)).thenReturn(1L);
        when(assignmentMapper.findAnnotationDocument(1L, 2L, "ADJUDICATOR", true)).thenReturn(doc);
        when(taskMapper.findById(1L)).thenReturn(task("ACTIVE"));
        when(documentMapper.findByTaskAndId(1L, 1L)).thenReturn(doc("CONFIRMED"));
        when(assignmentMapper.findByDocAndAssignee(1L, 2L, "ADJUDICATOR"))
                .thenReturn(assignmentOf(7L, 2L, "ADJUDICATOR", "ACTIVE"));
        assertSame(doc, service.requireAnnotationDocument(1L, 1L, 2L, "ADJUDICATOR", true));
    }

    // ---- list ----

    @Test
    void listRejectsMissingTask() {
        when(taskMapper.findById(1L)).thenReturn(null);
        BusinessException ex = assertThrows(BusinessException.class, () -> service.list(1L, null));
        assertEquals(ErrorCode.TASK_NOT_FOUND, ex.getErrorCode());
    }

    @Test
    void listReturnsAssignmentsOfTask() {
        when(taskMapper.findById(1L)).thenReturn(task("DRAFT"));
        when(assignmentMapper.listByTask(1L, 1L)).thenReturn(List.of(assignment("ACTIVE")));
        List<AssignmentVO> list = service.list(1L, 1L);
        assertEquals(1, list.size());
        assertEquals(2L, list.get(0).assigneeId());
        assertEquals("ANNOTATOR", list.get(0).assignmentRole());
    }

    // ---- assign ----

    @Test
    void assignRejectsNonDraftTask() {
        when(taskMapper.findById(1L)).thenReturn(task("ACTIVE"));
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.assign(1L, batch(item(1L, 3L, 2L, 6L)), 1L));
        assertEquals(ErrorCode.TASK_STATUS_INVALID, ex.getErrorCode());
        verifyNoInteractions(documentMapper, assignmentMapper);
    }

    @Test
    void assignRejectsDuplicateDocumentInBatch() {
        when(taskMapper.findById(1L)).thenReturn(task("DRAFT"));
        when(documentMapper.findByTaskAndId(1L, 1L)).thenReturn(doc("CONFIRMED"));
        stubUser(2L, "ANNOTATOR");
        stubUser(6L, "ANNOTATOR");
        stubUser(3L, "ADJUDICATOR");
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.assign(1L, batch(item(1L, 3L, 2L, 6L), item(1L, 3L, 2L, 6L)), 1L));
        assertEquals(ErrorCode.ASSIGNMENT_INVALID, ex.getErrorCode());
        verify(assignmentMapper, never()).upsert(any(Assignment.class));
    }

    @Test
    void assignRejectsDocumentNotInTask() {
        when(taskMapper.findById(1L)).thenReturn(task("DRAFT"));
        when(documentMapper.findByTaskAndId(1L, 1L)).thenReturn(null);
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.assign(1L, batch(item(1L, 3L, 2L, 6L)), 1L));
        assertEquals(ErrorCode.DOCUMENT_NOT_FOUND, ex.getErrorCode());
    }

    @Test
    void assignRejectsUnconfirmedDocument() {
        when(taskMapper.findById(1L)).thenReturn(task("DRAFT"));
        when(documentMapper.findByTaskAndId(1L, 1L)).thenReturn(doc("PARSED"));
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.assign(1L, batch(item(1L, 3L, 2L, 6L)), 1L));
        assertEquals(ErrorCode.EXTRACT_NOT_CONFIRMED, ex.getErrorCode());
    }

    @Test
    void assignRejectsTooFewOrTooManyAnnotators() {
        when(taskMapper.findById(1L)).thenReturn(task("DRAFT"));
        when(documentMapper.findByTaskAndId(1L, 1L)).thenReturn(doc("CONFIRMED"));
        BusinessException tooFew = assertThrows(BusinessException.class,
                () -> service.assign(1L, batch(item(1L, 3L, 2L)), 1L));
        assertEquals(ErrorCode.ASSIGNMENT_INVALID, tooFew.getErrorCode());
        BusinessException tooMany = assertThrows(BusinessException.class,
                () -> service.assign(1L, batch(item(1L, 3L, 2L, 6L, 7L, 8L, 9L, 10L)), 1L));
        assertEquals(ErrorCode.ASSIGNMENT_INVALID, tooMany.getErrorCode());
    }

    @Test
    void assignRejectsAdjudicatorAlsoAnnotating() {
        when(taskMapper.findById(1L)).thenReturn(task("DRAFT"));
        when(documentMapper.findByTaskAndId(1L, 1L)).thenReturn(doc("CONFIRMED"));
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.assign(1L, batch(item(1L, 3L, 2L, 3L)), 1L));
        assertEquals(ErrorCode.ASSIGNMENT_INVALID, ex.getErrorCode());
        verifyNoInteractions(userMapper);
    }

    @Test
    void assignRejectsUserWithoutRoleOrInactive() {
        when(taskMapper.findById(1L)).thenReturn(task("DRAFT"));
        when(documentMapper.findByTaskAndId(1L, 1L)).thenReturn(doc("CONFIRMED"));
        User annotator = new User();
        annotator.setUserId(2L);
        annotator.setStatus("ACTIVE");
        when(userMapper.findById(2L)).thenReturn(annotator);
        when(userMapper.countActiveRole(2L, "ANNOTATOR")).thenReturn(0L);
        stubUser(6L, "ANNOTATOR");
        stubUser(3L, "ADJUDICATOR");
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.assign(1L, batch(item(1L, 3L, 2L, 6L)), 1L));
        assertEquals(ErrorCode.ASSIGNMENT_ROLE_MISMATCH, ex.getErrorCode());
        verify(assignmentMapper, never()).upsert(any(Assignment.class));
    }

    @Test
    void assignCreatesAllSeatsAndCountsThem() {
        when(taskMapper.findById(1L)).thenReturn(task("DRAFT"));
        when(documentMapper.findByTaskAndId(1L, 1L)).thenReturn(doc("CONFIRMED"));
        stubUser(2L, "ANNOTATOR");
        stubUser(6L, "ANNOTATOR");
        stubUser(3L, "ADJUDICATOR");
        when(assignmentMapper.listActiveByDoc(1L)).thenReturn(List.of());
        when(assignmentMapper.listByTask(1L, null)).thenReturn(List.of(assignment("ACTIVE")));
        AssignmentVO.Batch result = service.assign(1L, batch(item(1L, 3L, 2L, 6L)), 1L);
        assertEquals(3, result.createdCount());
        verify(assignmentMapper, times(3)).upsert(any(Assignment.class));
        verify(assignmentMapper, never()).revokeById(anyLong());
    }

    @Test
    void assignKeepsExistingRevokesRemovedAndCountsNew() {
        when(taskMapper.findById(1L)).thenReturn(task("DRAFT"));
        when(documentMapper.findByTaskAndId(1L, 1L)).thenReturn(doc("CONFIRMED"));
        stubUser(2L, "ANNOTATOR");
        stubUser(7L, "ANNOTATOR");
        stubUser(3L, "ADJUDICATOR");
        when(assignmentMapper.listActiveByDoc(1L)).thenReturn(List.of(
                assignmentOf(11L, 2L, "ANNOTATOR", "ACTIVE"),
                assignmentOf(12L, 6L, "ANNOTATOR", "ACTIVE"),
                assignmentOf(13L, 3L, "ADJUDICATOR", "ACTIVE")));
        when(assignmentMapper.listByTask(1L, null)).thenReturn(List.of(assignment("ACTIVE")));
        AssignmentVO.Batch result = service.assign(1L, batch(item(1L, 3L, 2L, 7L)), 1L);
        assertEquals(1, result.createdCount());
        verify(assignmentMapper).revokeById(12L);
        verify(assignmentMapper, never()).revokeById(11L);
        verify(assignmentMapper, never()).revokeById(13L);
        verify(assignmentMapper, times(2)).upsert(any(Assignment.class));
    }

    @Test
    void assignReplacesAdjudicatorAndCountsNewSeat() {
        when(taskMapper.findById(1L)).thenReturn(task("DRAFT"));
        when(documentMapper.findByTaskAndId(1L, 1L)).thenReturn(doc("CONFIRMED"));
        stubUser(2L, "ANNOTATOR");
        stubUser(6L, "ANNOTATOR");
        stubUser(8L, "ADJUDICATOR");
        when(assignmentMapper.listActiveByDoc(1L)).thenReturn(List.of(
                assignmentOf(11L, 2L, "ANNOTATOR", "ACTIVE"),
                assignmentOf(12L, 6L, "ANNOTATOR", "ACTIVE"),
                assignmentOf(13L, 3L, "ADJUDICATOR", "ACTIVE")));
        when(assignmentMapper.listByTask(1L, null)).thenReturn(List.of(assignment("ACTIVE")));
        AssignmentVO.Batch result = service.assign(1L, batch(item(1L, 8L, 2L, 6L)), 1L);
        assertEquals(1, result.createdCount());
        verify(assignmentMapper).revokeById(13L);
        verify(assignmentMapper, never()).revokeById(11L);
        verify(assignmentMapper, never()).revokeById(12L);
        verify(assignmentMapper, times(3)).upsert(any(Assignment.class));
    }

    // ---- update ----

    @Test
    void updateRejectsNonDraftTask() {
        when(taskMapper.findById(1L)).thenReturn(task("ACTIVE"));
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.update(1L, 7L, new TaskRequests.AssignmentUpdate(2L, "ANNOTATOR"), 1L));
        assertEquals(ErrorCode.TASK_STATUS_INVALID, ex.getErrorCode());
        verify(assignmentMapper, never()).findById(anyLong());
    }

    @Test
    void updateRejectsMissingOrRevokedOrForeignAssignment() {
        when(taskMapper.findById(1L)).thenReturn(task("DRAFT"));
        when(assignmentMapper.findById(7L)).thenReturn(null);
        BusinessException missing = assertThrows(BusinessException.class,
                () -> service.update(1L, 7L, new TaskRequests.AssignmentUpdate(2L, "ANNOTATOR"), 1L));
        assertEquals(ErrorCode.ASSIGNMENT_NOT_FOUND, missing.getErrorCode());

        when(assignmentMapper.findById(8L)).thenReturn(assignmentOf(8L, 2L, "ANNOTATOR", "REVOKED"));
        BusinessException revoked = assertThrows(BusinessException.class,
                () -> service.update(1L, 8L, new TaskRequests.AssignmentUpdate(2L, "ANNOTATOR"), 1L));
        assertEquals(ErrorCode.ASSIGNMENT_NOT_FOUND, revoked.getErrorCode());

        Assignment foreign = assignmentOf(9L, 2L, "ANNOTATOR", "ACTIVE");
        foreign.setTaskId(2L);
        when(assignmentMapper.findById(9L)).thenReturn(foreign);
        BusinessException mismatched = assertThrows(BusinessException.class,
                () -> service.update(1L, 9L, new TaskRequests.AssignmentUpdate(2L, "ANNOTATOR"), 1L));
        assertEquals(ErrorCode.ASSIGNMENT_NOT_FOUND, mismatched.getErrorCode());
    }

    @Test
    void updateReturnsCurrentWhenAssigneeAndRoleUnchanged() {
        Assignment current = assignment("ACTIVE");
        when(taskMapper.findById(1L)).thenReturn(task("DRAFT"));
        when(assignmentMapper.findById(7L)).thenReturn(current);
        AssignmentVO vo = service.update(1L, 7L, new TaskRequests.AssignmentUpdate(2L, "ANNOTATOR"), 1L);
        assertEquals(7L, vo.assignmentId());
        verifyNoInteractions(userMapper);
        verify(assignmentMapper, never()).revokeById(anyLong());
        verify(assignmentMapper, never()).upsert(any(Assignment.class));
    }

    @Test
    void updateRejectsInvalidTargetRole() {
        when(taskMapper.findById(1L)).thenReturn(task("DRAFT"));
        when(assignmentMapper.findById(7L)).thenReturn(assignment("ACTIVE"));
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.update(1L, 7L, new TaskRequests.AssignmentUpdate(8L, "OBSERVER"), 1L));
        assertEquals(ErrorCode.ASSIGNMENT_INVALID, ex.getErrorCode());
    }

    @Test
    void updateRejectsMissingRoleHolder() {
        when(taskMapper.findById(1L)).thenReturn(task("DRAFT"));
        when(assignmentMapper.findById(7L)).thenReturn(assignment("ACTIVE"));
        when(userMapper.findById(8L)).thenReturn(null);
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.update(1L, 7L, new TaskRequests.AssignmentUpdate(8L, "ANNOTATOR"), 1L));
        assertEquals(ErrorCode.ASSIGNMENT_ROLE_MISMATCH, ex.getErrorCode());
        verify(assignmentMapper, never()).revokeById(anyLong());
    }

    @Test
    void updateRejectsDuplicateUserAndRoleSeat() {
        when(taskMapper.findById(1L)).thenReturn(task("DRAFT"));
        when(assignmentMapper.findById(7L)).thenReturn(assignment("ACTIVE"));
        stubUser(8L, "ANNOTATOR");
        when(assignmentMapper.listActiveByDoc(1L)).thenReturn(List.of(
                assignmentOf(7L, 2L, "ANNOTATOR", "ACTIVE"),
                assignmentOf(8L, 8L, "ANNOTATOR", "ACTIVE"),
                assignmentOf(9L, 6L, "ANNOTATOR", "ACTIVE"),
                assignmentOf(10L, 3L, "ADJUDICATOR", "ACTIVE")));
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.update(1L, 7L, new TaskRequests.AssignmentUpdate(8L, "ANNOTATOR"), 1L));
        assertEquals(ErrorCode.ASSIGNMENT_INVALID, ex.getErrorCode());
        verify(assignmentMapper, never()).revokeById(anyLong());
    }

    @Test
    void updateRejectsAnnotatorCountBelowTwo() {
        when(taskMapper.findById(1L)).thenReturn(task("DRAFT"));
        when(assignmentMapper.findById(7L)).thenReturn(assignment("ACTIVE"));
        stubUser(8L, "ANNOTATOR");
        when(assignmentMapper.listActiveByDoc(1L)).thenReturn(List.of(
                assignmentOf(7L, 2L, "ANNOTATOR", "ACTIVE"),
                assignmentOf(10L, 3L, "ADJUDICATOR", "ACTIVE")));
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.update(1L, 7L, new TaskRequests.AssignmentUpdate(8L, "ANNOTATOR"), 1L));
        assertEquals(ErrorCode.ASSIGNMENT_INVALID, ex.getErrorCode());
    }

    @Test
    void updateRejectsAdjudicatorChangedToAnnotatorWithoutReplacement() {
        when(taskMapper.findById(1L)).thenReturn(task("DRAFT"));
        when(assignmentMapper.findById(10L))
                .thenReturn(assignmentOf(10L, 3L, "ADJUDICATOR", "ACTIVE"));
        stubUser(3L, "ANNOTATOR");
        when(assignmentMapper.listActiveByDoc(1L)).thenReturn(List.of(
                assignmentOf(7L, 2L, "ANNOTATOR", "ACTIVE"),
                assignmentOf(8L, 6L, "ANNOTATOR", "ACTIVE"),
                assignmentOf(10L, 3L, "ADJUDICATOR", "ACTIVE")));
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.update(1L, 10L, new TaskRequests.AssignmentUpdate(3L, "ANNOTATOR"), 1L));
        assertEquals(ErrorCode.ASSIGNMENT_INVALID, ex.getErrorCode());
        verify(assignmentMapper, never()).revokeById(anyLong());
    }

    @Test
    void updateRevokesCurrentAndUpsertsReplacementAnnotator() {
        when(taskMapper.findById(1L)).thenReturn(task("DRAFT"));
        when(assignmentMapper.findById(7L)).thenReturn(assignment("ACTIVE"));
        stubUser(8L, "ANNOTATOR");
        when(assignmentMapper.listActiveByDoc(1L)).thenReturn(List.of(
                assignmentOf(7L, 2L, "ANNOTATOR", "ACTIVE"),
                assignmentOf(8L, 6L, "ANNOTATOR", "ACTIVE"),
                assignmentOf(10L, 3L, "ADJUDICATOR", "ACTIVE")));
        Assignment saved = assignmentOf(15L, 8L, "ANNOTATOR", "ACTIVE");
        when(assignmentMapper.findByDocAndAssignee(1L, 8L, "ANNOTATOR")).thenReturn(saved);
        AssignmentVO vo = service.update(1L, 7L, new TaskRequests.AssignmentUpdate(8L, "ANNOTATOR"), 1L);
        assertEquals(15L, vo.assignmentId());
        verify(assignmentMapper).revokeById(7L);
        verify(assignmentMapper, never()).revokeById(10L);
        verify(assignmentMapper, times(1)).upsert(any(Assignment.class));
    }

    @Test
    void updateToAdjudicatorRevokesOtherAdjudicator() {
        when(taskMapper.findById(1L)).thenReturn(task("DRAFT"));
        when(assignmentMapper.findById(7L)).thenReturn(assignment("ACTIVE"));
        stubUser(2L, "ADJUDICATOR");
        when(assignmentMapper.listActiveByDoc(1L)).thenReturn(List.of(
                assignmentOf(7L, 2L, "ANNOTATOR", "ACTIVE"),
                assignmentOf(8L, 6L, "ANNOTATOR", "ACTIVE"),
                assignmentOf(9L, 7L, "ANNOTATOR", "ACTIVE"),
                assignmentOf(10L, 3L, "ADJUDICATOR", "ACTIVE")));
        Assignment saved = assignmentOf(14L, 2L, "ADJUDICATOR", "ACTIVE");
        when(assignmentMapper.findByDocAndAssignee(1L, 2L, "ADJUDICATOR")).thenReturn(saved);
        AssignmentVO vo = service.update(1L, 7L, new TaskRequests.AssignmentUpdate(2L, "ADJUDICATOR"), 1L);
        assertEquals(14L, vo.assignmentId());
        assertEquals("ADJUDICATOR", vo.assignmentRole());
        verify(assignmentMapper).revokeById(7L);
        verify(assignmentMapper).revokeById(10L);
        verify(assignmentMapper, times(1)).upsert(any(Assignment.class));
    }

    @Test
    void updateMapsDuplicateKeyToAssignmentInvalid() {
        when(taskMapper.findById(1L)).thenReturn(task("DRAFT"));
        when(assignmentMapper.findById(7L)).thenReturn(assignment("ACTIVE"));
        stubUser(8L, "ANNOTATOR");
        when(assignmentMapper.listActiveByDoc(1L)).thenReturn(List.of(
                assignmentOf(7L, 2L, "ANNOTATOR", "ACTIVE"),
                assignmentOf(8L, 6L, "ANNOTATOR", "ACTIVE"),
                assignmentOf(10L, 3L, "ADJUDICATOR", "ACTIVE")));
        when(assignmentMapper.upsert(any(Assignment.class))).thenThrow(new DuplicateKeyException("dup"));
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.update(1L, 7L, new TaskRequests.AssignmentUpdate(8L, "ANNOTATOR"), 1L));
        assertEquals(ErrorCode.ASSIGNMENT_INVALID, ex.getErrorCode());
        verify(assignmentMapper).revokeById(7L);
    }

    @Test
    void updateRejectsWhenReloadedSeatIsNotActive() {
        when(taskMapper.findById(1L)).thenReturn(task("DRAFT"));
        when(assignmentMapper.findById(7L)).thenReturn(assignment("ACTIVE"));
        stubUser(8L, "ANNOTATOR");
        when(assignmentMapper.listActiveByDoc(1L)).thenReturn(List.of(
                assignmentOf(7L, 2L, "ANNOTATOR", "ACTIVE"),
                assignmentOf(8L, 6L, "ANNOTATOR", "ACTIVE"),
                assignmentOf(10L, 3L, "ADJUDICATOR", "ACTIVE")));
        when(assignmentMapper.findByDocAndAssignee(1L, 8L, "ANNOTATOR")).thenReturn(null);
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.update(1L, 7L, new TaskRequests.AssignmentUpdate(8L, "ANNOTATOR"), 1L));
        assertEquals(ErrorCode.ASSIGNMENT_NOT_FOUND, ex.getErrorCode());
    }
}