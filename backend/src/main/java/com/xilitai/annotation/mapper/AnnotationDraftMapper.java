package com.xilitai.annotation.mapper;

import org.apache.ibatis.annotations.Param;
import java.time.LocalDateTime;

/** 所有查询均限定标注者，调用方根据认证身份提供 annotatorId。 */
public interface AnnotationDraftMapper {
    record DraftState(int version, long updatedBy, LocalDateTime updatedAt, String status) {}

    int advanceVersion(@Param("docId") long docId, @Param("annotatorId") long annotatorId,
                       @Param("expectedVersion") int expectedVersion);

    DraftState findForUpdate(@Param("docId") long docId, @Param("annotatorId") long annotatorId);
}
