package com.xilitai.task.mapper;

import com.xilitai.task.model.LabelConfig;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface LabelConfigMapper {

    List<LabelConfig> listByTask(@Param("taskId") Long taskId);

    int deleteByTask(@Param("taskId") Long taskId);

    int batchInsert(@Param("items") List<LabelConfig> items);

    int freezeByTask(@Param("taskId") Long taskId);
}