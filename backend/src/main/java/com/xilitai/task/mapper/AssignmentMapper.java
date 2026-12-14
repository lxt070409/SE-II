package com.xilitai.task.mapper;

import com.xilitai.task.model.Assignment;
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

    int upsert(Assignment assignment);

    int revokeById(@Param("assignmentId") Long assignmentId);

    int updateAssignee(@Param("assignmentId") Long assignmentId, @Param("assigneeId") Long assigneeId,
                       @Param("assignmentRole") String assignmentRole);
}