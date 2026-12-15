package com.xilitai.annotation.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import java.time.LocalDateTime;

/** 所有查询均限定标注者，调用方根据认证身份提供 annotatorId。 */
// @Mapper 不可省：XilitaiApplication 的 @MapperScan(annotationClass = Mapper.class) 只登记带注解的接口，
// 缺注解时不会生成 bean，AnnotationDraftService 注入失败会让整个上下文启动失败。
@Mapper
public interface AnnotationDraftMapper {
    record DraftState(int version, long updatedBy, LocalDateTime updatedAt, String status) {}

    int advanceVersion(@Param("docId") long docId, @Param("annotatorId") long annotatorId,
                       @Param("expectedVersion") int expectedVersion);

    DraftState findForUpdate(@Param("docId") long docId, @Param("annotatorId") long annotatorId);
}
