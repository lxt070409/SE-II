package com.xilitai.task.mapper;

import com.xilitai.task.model.DocumentRecord;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface DocumentMapper {

    int insert(DocumentRecord document);

    int updateExtract(DocumentRecord document);

    DocumentRecord findById(@Param("docId") Long docId);

    DocumentRecord findByTaskAndId(@Param("taskId") Long taskId, @Param("docId") Long docId);

    List<DocumentRecord> listByTask(@Param("taskId") Long taskId, @Param("extractStatus") String extractStatus,
                                    @Param("keyword") String keyword, @Param("offset") int offset,
                                    @Param("size") int size);

    long countByTask(@Param("taskId") Long taskId, @Param("extractStatus") String extractStatus,
                     @Param("keyword") String keyword);

    List<DocumentRecord> listAllByTask(@Param("taskId") Long taskId);

    List<DocumentRecord> listMine(@Param("userId") Long userId, @Param("taskId") Long taskId,
                                  @Param("offset") int offset, @Param("size") int size);

    long countMine(@Param("userId") Long userId, @Param("taskId") Long taskId);

    long countByCaseVersion(@Param("taskId") Long taskId, @Param("caseNo") String caseNo,
                            @Param("docVersion") String docVersion);
}