package com.xilitai.export.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 创建导出任务请求（UC-17，operationId: export.create）。
 *
 * @param formats               导出格式，六种格式可多选，不允许重复
 * @param scope                 导出留痕范围，缺省 DOCUMENT（当前仅支持单文书导出）
 * @param fileName              自定义文件名前缀，可空；缺省按命名规则生成
 * @param includeRelationDiagram 是否附带关系图，缺省 true
 * @param guideVersion          指定指南版本，缺省取任务绑定的指南版本
 */
public record ExportCreateRequest(
        @NotEmpty @Size(min = 1, max = 6)
        List<@Pattern(regexp = "JSON|XLSX|SVG|PNG|JPG|ZIP", message = "不支持的导出格式") String> formats,
        @Pattern(regexp = "DOCUMENT|TASK|STAT", message = "不支持的导出范围") String scope,
        @Size(max = 200, message = "文件名不能超过 200 个字符") String fileName,
        Boolean includeRelationDiagram,
        @Size(max = 32, message = "指南版本不能超过 32 个字符") String guideVersion) {
}
