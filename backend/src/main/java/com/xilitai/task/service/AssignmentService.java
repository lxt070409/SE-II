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
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

@Service
public class AssignmentService {

    private final AssignmentMapper assignmentMapper;
    private final DocumentMapper documentMapper;
    private final TaskMapper taskMapper;
    private final UserMapper userMapper;

    public AssignmentService(AssignmentMapper assignmentMapper, DocumentMapper documentMapper,
                             TaskMapper taskMapper, UserMapper userMapper) {
        this.assignmentMapper = assignmentMapper;
        this.documentMapper = documentMapper;
        this.taskMapper = taskMapper;
        this.userMapper = userMapper;
    }

    /**
     * 范围鉴权入口：取某用户在某文书上的生效分配，供标注域（B）的 workbench／提交类接口调用。
     *
     * <p>契约只声明角色（{@code roles} claim），「谁能标哪份文书」由 res_assignment 判定，
     * 见 docs/decisions/2026-12-15-A-demo-accounts-and-doc-baseline.md 决定 4。B 侧不要自行查 mapper，
     * 统一走本方法，错误码口径为 A 域既有码，不新增：
     * <ul>
     *   <li>任务不存在 → 2001；任务未发布（DRAFT）→ 2002；</li>
     *   <li>文书不属于该任务 → 2004；文书未确认提取 → 2005；</li>
     *   <li>角色入参非 ANNOTATOR／ADJUDICATOR → 2008；</li>
     *   <li>无生效分配（未分配或已撤销）→ 1002（越权，不泄露是否存在过分配）。</li>
     * </ul>
     */
    public Assignment requireActiveAssignment(Long taskId, Long docId, Long userId, String assignmentRole) {
        if (!"ANNOTATOR".equals(assignmentRole) && !"ADJUDICATOR".equals(assignmentRole)) {
            throw new BusinessException(ErrorCode.ASSIGNMENT_INVALID, "分配角色只能为 ANNOTATOR 或 ADJUDICATOR");
        }
        Task task = requireTask(taskId);
        if ("DRAFT".equals(task.getStatus())) {
            throw new BusinessException(ErrorCode.TASK_STATUS_INVALID, "任务未发布，不可进入标注");
        }
        DocumentRecord doc = documentMapper.findByTaskAndId(taskId, docId);
        if (doc == null) {
            throw new BusinessException(ErrorCode.DOCUMENT_NOT_FOUND);
        }
        if (!"CONFIRMED".equals(doc.getExtractStatus())) {
            throw new BusinessException(ErrorCode.EXTRACT_NOT_CONFIRMED);
        }
        if (userId == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
        Assignment assignment = assignmentMapper.findByDocAndAssignee(docId, userId, assignmentRole);
        if (assignment == null || !"ACTIVE".equals(assignment.getStatus())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "该用户在此文书上没有生效分配");
        }
        return assignment;
    }

    /** 范围判定沿用统一入口。写入时先做当前读，核对分配 ID，锁持续到调用方事务结束。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public AssignmentVO.AnnotationDocument requireAnnotationDocument(Long taskId, long docId, long actor,
                                                                      String role, boolean writing) {
        if ("ADJUDICATOR".equals(role) && writing && assignmentMapper.lockDocument(docId) == null) {
            throw new BusinessException(ErrorCode.DOCUMENT_NOT_FOUND);
        }
        var document = assignmentMapper.findAnnotationDocument(docId, actor, role, writing);
        if (document == null) throw new BusinessException(ErrorCode.DOCUMENT_NOT_FOUND);
        long task = taskId == null ? document.taskId() : taskId;
        Assignment active = requireActiveAssignment(task, docId, actor, role);
        if (document.assignmentId() == null || !document.assignmentId().equals(active.getAssignmentId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        return document;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public List<AssignmentVO.Annotator> listAnnotatorsForShare(long taskId, long docId) {
        return assignmentMapper.listAnnotatorsForShare(taskId, docId);
    }

    public List<AssignmentVO.ReviewAssignment> listReviewAssignments(long actor, Long taskId, String cause) {
        return assignmentMapper.listReviewAssignments(actor, taskId, cause);
    }

    public List<AssignmentVO> list(Long taskId, Long docId) {
        requireTask(taskId);
        return assignmentMapper.listByTask(taskId, docId).stream().map(AssignmentVO::from).toList();
    }

    @Transactional(rollbackFor = Exception.class)
    public AssignmentVO.Batch assign(Long taskId, TaskRequests.AssignmentBatch req, Long operatorId) {
        Task task = requireTask(taskId);
        if (!"DRAFT".equals(task.getStatus())) {
            throw new BusinessException(ErrorCode.TASK_STATUS_INVALID, "仅草稿任务可调整分配");
        }
        Set<Long> docIds = new LinkedHashSet<>();
        for (TaskRequests.AssignmentItem item : req.assignments()) {
            if (!docIds.add(item.docId())) {
                throw new BusinessException(ErrorCode.ASSIGNMENT_INVALID, "同一文书不能重复分配");
            }
            DocumentRecord doc = documentMapper.findByTaskAndId(taskId, item.docId());
            if (doc == null) {
                throw new BusinessException(ErrorCode.DOCUMENT_NOT_FOUND);
            }
            if (!"CONFIRMED".equals(doc.getExtractStatus())) {
                throw new BusinessException(ErrorCode.EXTRACT_NOT_CONFIRMED);
            }
            Set<Long> annotators = new LinkedHashSet<>(item.annotatorIds());
            if (annotators.size() < 2 || annotators.size() > 5) {
                throw new BusinessException(ErrorCode.ASSIGNMENT_INVALID, "每份文书须分配 2～5 名不重复的标注员");
            }
            if (annotators.contains(item.adjudicatorId())) {
                throw new BusinessException(ErrorCode.ASSIGNMENT_INVALID, "同一人不能同时担任标注员与裁定责任人");
            }
            for (Long annotatorId : annotators) {
                validateUserRole(annotatorId, "ANNOTATOR");
            }
            validateUserRole(item.adjudicatorId(), "ADJUDICATOR");
        }
        int createdCount = 0;
        for (TaskRequests.AssignmentItem item : req.assignments()) {
            Long docId = item.docId();
            Set<Long> targetAnnotators = new LinkedHashSet<>(item.annotatorIds());
            List<Assignment> active = assignmentMapper.listActiveByDoc(docId);
            Set<Long> activeAnnotators = new LinkedHashSet<>();
            Assignment activeAdjudicator = null;
            for (Assignment assignment : active) {
                if ("ANNOTATOR".equals(assignment.getAssignmentRole())) {
                    activeAnnotators.add(assignment.getAssigneeId());
                    if (!targetAnnotators.contains(assignment.getAssigneeId())) {
                        assignmentMapper.revokeById(assignment.getAssignmentId());
                    }
                } else if ("ADJUDICATOR".equals(assignment.getAssignmentRole())) {
                    activeAdjudicator = assignment;
                }
            }
            for (Long annotatorId : targetAnnotators) {
                if (!activeAnnotators.contains(annotatorId)) {
                    createdCount++;
                }
                upsert(taskId, docId, annotatorId, "ANNOTATOR", operatorId);
            }
            if (activeAdjudicator == null
                    || !activeAdjudicator.getAssigneeId().equals(item.adjudicatorId())) {
                if (activeAdjudicator != null) {
                    assignmentMapper.revokeById(activeAdjudicator.getAssignmentId());
                }
                createdCount++;
                upsert(taskId, docId, item.adjudicatorId(), "ADJUDICATOR", operatorId);
            }
        }
        List<AssignmentVO> assignments = assignmentMapper.listByTask(taskId, null).stream()
                .map(AssignmentVO::from).toList();
        return new AssignmentVO.Batch(createdCount, assignments);
    }

    @Transactional(rollbackFor = Exception.class)
    public AssignmentVO update(Long taskId, Long assignmentId, TaskRequests.AssignmentUpdate req,
                               Long operatorId) {
        Task task = requireTask(taskId);
        if (!"DRAFT".equals(task.getStatus())) {
            throw new BusinessException(ErrorCode.TASK_STATUS_INVALID, "仅草稿任务可调整分配");
        }
        Assignment current = assignmentMapper.findById(assignmentId);
        if (current == null || !taskId.equals(current.getTaskId())
                || !"ACTIVE".equals(current.getStatus())) {
            throw new BusinessException(ErrorCode.ASSIGNMENT_NOT_FOUND);
        }
        String targetRole = req.assignmentRole() == null || req.assignmentRole().isBlank()
                ? current.getAssignmentRole() : req.assignmentRole();
        if (!"ANNOTATOR".equals(targetRole) && !"ADJUDICATOR".equals(targetRole)) {
            throw new BusinessException(ErrorCode.ASSIGNMENT_INVALID, "分配角色只能为 ANNOTATOR 或 ADJUDICATOR");
        }
        Long targetUser = req.assigneeId();
        if (current.getAssigneeId().equals(targetUser) && current.getAssignmentRole().equals(targetRole)) {
            return AssignmentVO.from(current);
        }
        validateUserRole(targetUser, targetRole);
        Long docId = current.getDocId();
        List<Assignment> active = assignmentMapper.listActiveByDoc(docId);
        long otherAnnotators = active.stream()
                .filter(a -> "ANNOTATOR".equals(a.getAssignmentRole())
                        && !a.getAssignmentId().equals(assignmentId))
                .count();
        for (Assignment other : active) {
            if (!other.getAssignmentId().equals(assignmentId)
                    && targetRole.equals(other.getAssignmentRole())
                    && targetUser.equals(other.getAssigneeId())) {
                throw new BusinessException(ErrorCode.ASSIGNMENT_INVALID, "该用户已在此文书担任相同角色");
            }
        }
        if ("ANNOTATOR".equals(targetRole)) {
            if ("ADJUDICATOR".equals(current.getAssignmentRole())) {
                throw new BusinessException(ErrorCode.ASSIGNMENT_INVALID,
                        "每份文书必须有且仅有一名裁定责任人，请先指定新的裁定责任人");
            }
            long annotatorsAfter = otherAnnotators + 1;
            if (annotatorsAfter < 2 || annotatorsAfter > 5) {
                throw new BusinessException(ErrorCode.ASSIGNMENT_INVALID, "每份文书须有 2～5 名标注员");
            }
        } else {
            long annotatorsAfter = otherAnnotators;
            if (annotatorsAfter < 2 || annotatorsAfter > 5) {
                throw new BusinessException(ErrorCode.ASSIGNMENT_INVALID, "每份文书须有 2～5 名标注员");
            }
        }
        try {
            assignmentMapper.revokeById(assignmentId);
            if ("ADJUDICATOR".equals(targetRole)) {
                for (Assignment other : active) {
                    if (!other.getAssignmentId().equals(assignmentId)
                            && "ADJUDICATOR".equals(other.getAssignmentRole())) {
                        assignmentMapper.revokeById(other.getAssignmentId());
                    }
                }
            }
            upsert(taskId, docId, targetUser, targetRole, operatorId);
        } catch (DuplicateKeyException ex) {
            throw new BusinessException(ErrorCode.ASSIGNMENT_INVALID, "分配与现有记录冲突");
        }
        Assignment result = assignmentMapper.findByDocAndAssignee(docId, targetUser, targetRole);
        if (result == null || !"ACTIVE".equals(result.getStatus())) {
            throw new BusinessException(ErrorCode.ASSIGNMENT_NOT_FOUND);
        }
        return AssignmentVO.from(result);
    }

    private void upsert(Long taskId, Long docId, Long assigneeId, String role, Long operatorId) {
        Assignment assignment = new Assignment();
        assignment.setTaskId(taskId);
        assignment.setDocId(docId);
        assignment.setAssigneeId(assigneeId);
        assignment.setAssignmentRole(role);
        assignment.setAssignedBy(operatorId);
        assignmentMapper.upsert(assignment);
    }

    private void validateUserRole(Long userId, String role) {
        if (userId == null) {
            throw new BusinessException(ErrorCode.ASSIGNMENT_ROLE_MISMATCH);
        }
        User user = userMapper.findById(userId);
        if (user == null || !"ACTIVE".equals(user.getStatus())
                || userMapper.countActiveRole(userId, role) == 0) {
            throw new BusinessException(ErrorCode.ASSIGNMENT_ROLE_MISMATCH,
                    "用户 " + userId + " 不具备 " + role + " 角色或已停用");
        }
    }

    private Task requireTask(Long taskId) {
        Task task = taskMapper.findById(taskId);
        if (task == null) {
            throw new BusinessException(ErrorCode.TASK_NOT_FOUND);
        }
        return task;
    }
}
