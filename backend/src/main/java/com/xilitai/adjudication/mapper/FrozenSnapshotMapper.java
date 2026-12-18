package com.xilitai.adjudication.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 科研侧只读查询：供教学域派生标准答案时读取冻结快照与原文。 */
@Mapper
public interface FrozenSnapshotMapper {

    FrozenSource findFrozenSource(@Param("docId") long docId);

    record FrozenSource(long docId, String textSnapshot, Long freezeId, String guideVersion, String payload) {
    }
}
