package com.xilitai.export.vo;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 标注质量统计结果（UC-18，operationId: quality.stats）。
 */
public record QualityStatsVO(String dimension, Long taskId, LocalDate from, LocalDate to,
                             Long annotatorId, LocalDateTime computedAt, List<QualityStatItemVO> items,
                             int frozenDocCount, int completelyConsistentDocCount,
                             Long reportId, int comparableThreshold) {
}
