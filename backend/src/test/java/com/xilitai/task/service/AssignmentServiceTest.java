package com.xilitai.task.service;

import com.xilitai.common.web.BusinessException;
import com.xilitai.common.web.ErrorCode;
import com.xilitai.task.mapper.AssignmentMapper;
import com.xilitai.task.mapper.DocumentMapper;
import com.xilitai.task.mapper.TaskMapper;
import com.xilitai.task.model.Assignment;
import com.xilitai.task.model.DocumentRecord;
import com.xilitai.task.model.Task;
import com.xilitai.user.mapper.UserMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** requireActiveAssignment 的范围鉴权口径（供 B 的标注域接口复用）。 */
class AssignmentServiceTest {

    private AssignmentMapper assignmentMapper;
    private DocumentMapper documentMapper;
    private TaskMapper taskMapper;
    private AssignmentService service;

    @BeforeEach
    void setUp() {
        assignmentMapper = mock(AssignmentMapper.class);
        documentMapper = mock(DocumentMapper.class);
        taskMapper = mock(TaskMapper.class);
        service = new AssignmentService(assignmentMapper, documentMapper, taskMapper, mock(UserMapper.class));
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
        Assignment assignment = new Assignment();
        assignment.setAssignmentId(7L);
        assignment.setTaskId(1L);
        assignment.setDocId(1L);
        assignment.setAssigneeId(2L);
        assignment.setAssignmentRole("ANNOTATOR");
        assignment.setStatus(status);
        return assignment;
    }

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
}
