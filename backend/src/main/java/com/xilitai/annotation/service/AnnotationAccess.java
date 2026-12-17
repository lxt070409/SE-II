package com.xilitai.annotation.service;

import com.xilitai.common.security.AuthUserContext;
import com.xilitai.common.security.SecurityService;
import com.xilitai.common.web.BusinessException;
import com.xilitai.common.web.ErrorCode;
import com.xilitai.task.service.AssignmentService;
import com.xilitai.task.vo.AssignmentVO.*;
import org.springframework.stereotype.Component;

import java.util.List;

/** D 校验激活角色，A 校验任务、文书和分配。调用者只使用服务端身份。 */
@Component
final class AnnotationAccess {
    private final SecurityService security;
    private final AssignmentService assignments;

    AnnotationAccess(SecurityService security, AssignmentService assignments) {
        this.security = security;
        this.assignments = assignments;
    }

    private void requireRole(AuthUserContext user, String role) {
        security.requireRole(user, role);
        if (!user.hasRole(role)) throw new BusinessException(ErrorCode.FORBIDDEN);
    }

    AnnotationDocument document(AuthUserContext user, Long taskId, long docId, String role, boolean writing) {
        requireRole(user, role);
        return assignments.requireAnnotationDocument(taskId, docId, user.userId(), role, writing);
    }

    List<Annotator> annotators(AnnotationDocument document) {
        return assignments.listAnnotatorsForShare(document.taskId(), document.docId());
    }

    List<ReviewAssignment> reviewAssignments(AuthUserContext user, Long taskId, String cause) {
        requireRole(user, "ADJUDICATOR");
        return assignments.listReviewAssignments(user.userId(), taskId, cause);
    }
}
