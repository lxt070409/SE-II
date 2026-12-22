package com.xilitai.export.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.List;

/**
 * 批量导出请求（UC-17，operationId: export.createBatch）。
 *
 * @param formats                导出格式；TASK 支持六种格式，STAT 仅支持 XLSX/JSON
 * @param scope                  导出范围：TASK 任务批量 / STAT 统计报表
 * @param taskId                 TASK 必填；STAT 可选，用于筛选任务
 * @param from                   STAT 可选，按冻结时间筛选（含）
 * @param to                     STAT 可选，按冻结时间筛选（含）
 * @param dimension              STAT 可选，缺省 TASK
 * @param annotatorId            STAT/任务按标注员过滤
 * @param reportId               STAT 可选，直接导出已归档的历史统计报表（提供时忽略其他统计筛选）
 * @param fileName               自定义文件名前缀，可空
 * @param includeRelationDiagram TASK 是否附带关系图，缺省 true
 * @param guideVersion           指南版本；提供时必须与冻结快照一致
 */
public record ExportBatchRequest(
        @NotEmpty @Size(min = 1, max = 6)
        List<@Pattern(regexp = "JSON|XLSX|SVG|PNG|JPG|ZIP", message = "不支持的导出格式") String> formats,
        @Pattern(regexp = "TASK|STAT", message = "批量导出范围为 TASK 或 STAT") String scope,
        Long taskId,
        LocalDate from,
        LocalDate to,
        @Pattern(regexp = "DOC|TASK|ANNOTATOR", message = "dimension 只能为 DOC、TASK 或 ANNOTATOR") String dimension,
        Long annotatorId,
        Long reportId,
        @Size(max = 200, message = "文件名不能超过 200 个字符") String fileName,
        Boolean includeRelationDiagram,
        @Size(max = 32, message = "指南版本不能超过 32 个字符") String guideVersion) {
}
