package com.xilitai.export.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** UC-17 导出留痕与 UC-18 质量统计的持久化查询（C 域 M4）。 */
@Mapper
public interface ExportMapper {

    /** 写入一条 PENDING 的导出留痕；生成主键回填到入参 map 的 exportId。 */
    int insertExport(Map<String, Object> param);

    ExportLogRow findById(@Param("exportId") long exportId);

    int markDone(@Param("exportId") long exportId, @Param("filePath") String filePath,
                 @Param("fileSize") long fileSize, @Param("sha256") String sha256,
                 @Param("exportedAt") LocalDateTime exportedAt, @Param("expiresAt") LocalDateTime expiresAt);

    int markFailed(@Param("exportId") long exportId, @Param("failureReason") String failureReason);

    int countByDocAndFileName(@Param("docId") long docId, @Param("fileName") String fileName);

    /** 文书是否已定稿冻结（res_freeze_snapshot 是否存在）。 */
    int countFreeze(@Param("docId") long docId);

    /** 单条已冻结文书的导出元信息（导出用）。 */
    FrozenDocRow findFrozenDoc(@Param("docId") long docId);

    /** 质量统计范围：已定稿冻结的文书（可按任务、定稿时间过滤）。 */
    List<FrozenDocRow> listFrozenDocs(@Param("taskId") Long taskId,
                                      @Param("fromAt") LocalDateTime fromAt,
                                      @Param("toAt") LocalDateTime toAt,
                                      @Param("adjudicatorId") Long adjudicatorId);

    int insertQualityStat(@Param("taskId") long taskId, @Param("docId") long docId,
                          @Param("okCount") int okCount, @Param("totalCount") int totalCount,
                          @Param("relOkCount") int relOkCount, @Param("relTotalCount") int relTotalCount,
                          @Param("sampleSize") int sampleSize);

    int countQualityStat(@Param("docId") long docId);

    record ExportLogRow(long exportId, String scope, Long taskId, Long docId, String formats,
                        String guideVersion, String fileName, String filePath, Long fileSize,
                        String sha256, String status, String failureReason, Long requestedBy,
                        LocalDateTime exportedAt, LocalDateTime expiresAt, LocalDateTime createdAt) {
    }

    record FrozenDocRow(long docId, long taskId, String taskNo, String caseNo, String docVersion,
                        String guideVersion, LocalDateTime frozenAt) {
    }
}
