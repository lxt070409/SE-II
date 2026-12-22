package com.xilitai.export.vo;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 质量统计历史报表（只读、按生成时点保存、不被后续数据覆盖）。
 */
public record QualityReportVO(long reportId, String dimension, Long taskId, LocalDate from, LocalDate to,
                              Long annotatorId, LocalDateTime statTime, int frozenDocCount,
                              int completelyConsistentDocCount, Long generatedBy) {
}
