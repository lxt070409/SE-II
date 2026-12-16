package com.xilitai.adjudication.vo;

/**
 * 比对条目统计（UC-13，C 域）。
 *
 * @param totalItems          本轮条目总数（未按 includeUnchanged 过滤）
 * @param conflictItems       分歧条目数
 * @param propositionConflicts 其中的命题分歧数
 * @param relationConflicts    其中的关系分歧数
 */
public record ComparisonSummaryVO(
        int totalItems,
        int conflictItems,
        int propositionConflicts,
        int relationConflicts) {
}
