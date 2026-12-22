package com.xilitai.export.vo;

/**
 * 导出前范围计数（operationId: export.scopeSummary）。
 */
public record ExportScopeSummaryVO(Long taskId, Long docId, int docCount, int propositionCount,
                                   int relationCount, int totalCount, String guideVersion) {
}
