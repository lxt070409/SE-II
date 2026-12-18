package com.xilitai.task.mapper;

import com.xilitai.task.model.Task;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface TaskMapper {

    int insert(Task task);

    int update(Task task);

    int updateGuideVersion(@Param("taskId") Long taskId, @Param("guideVersion") String guideVersion);

    int updatePublished(Task task);

    Task findById(@Param("taskId") Long taskId);

    /** 锁定任务行，串行化同一任务内的定稿联动，并使后续冻结检查走当前读。 */
    Task findByIdForUpdate(@Param("taskId") Long taskId);

    /** 仅当任务仍在进行中时置为 FROZEN；调用方须已持有任务行锁。 */
    int updateFrozenIfActive(@Param("taskId") Long taskId);

    List<Task> list(@Param("status") String status, @Param("cause") String cause,
                    @Param("keyword") String keyword, @Param("offset") int offset, @Param("size") int size);

    long count(@Param("status") String status, @Param("cause") String cause, @Param("keyword") String keyword);

    List<Task> listMine(@Param("userId") Long userId, @Param("status") String status,
                        @Param("offset") int offset, @Param("size") int size);

    long countMine(@Param("userId") Long userId, @Param("status") String status);

    String selectLatestTaskNo(@Param("prefix") String prefix);
}
