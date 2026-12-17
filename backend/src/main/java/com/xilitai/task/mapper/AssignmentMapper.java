package com.xilitai.task.mapper;

import com.xilitai.task.model.Assignment;
import com.xilitai.task.vo.AssignmentVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface AssignmentMapper {

    List<Assignment> listByTask(@Param("taskId") Long taskId, @Param("docId") Long docId);

    List<Assignment> listActiveByDoc(@Param("docId") Long docId);

    Assignment findById(@Param("assignmentId") Long assignmentId);

    Assignment findByDocAndAssignee(@Param("docId") Long docId, @Param("assigneeId") Long assigneeId,
                                   @Param("assignmentRole") String assignmentRole);

    AssignmentVO.AnnotationDocument findAnnotationDocument(
            @Param("docId") long docId, @Param("userId") long userId,
            @Param("role") String role, @Param("writing") boolean writing);

    Long lockDocument(@Param("docId") long docId);

    List<AssignmentVO.Annotator> listAnnotatorsForShare(@Param("taskId") long taskId, @Param("docId") long docId);

    List<AssignmentVO.ReviewAssignment> listReviewAssignments(
            @Param("actor") long actor, @Param("taskId") Long taskId, @Param("cause") String cause);

    int upsert(Assignment assignment);

    int revokeById(@Param("assignmentId") Long assignmentId);

    int updateAssignee(@Param("assignmentId") Long assignmentId, @Param("assigneeId") Long assigneeId,
                       @Param("assignmentRole") String assignmentRole);
}