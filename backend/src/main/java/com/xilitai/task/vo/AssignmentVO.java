package com.xilitai.task.vo;

import com.xilitai.task.model.Assignment;

import java.time.LocalDateTime;
import java.util.List;

public record AssignmentVO(Long assignmentId, Long taskId, Long docId, Long assigneeId,
                           String assigneeName, String assignmentRole, LocalDateTime assignedAt) {

    public static AssignmentVO from(Assignment assignment) {
        return new AssignmentVO(assignment.getAssignmentId(), assignment.getTaskId(),
                assignment.getDocId(), assignment.getAssigneeId(), assignment.getAssigneeName(),
                assignment.getAssignmentRole(), assignment.getAssignedAt());
    }

    public record Batch(Integer createdCount, List<AssignmentVO> assignments) {
    }

    public record ListData(List<AssignmentVO> items) {
    }
}