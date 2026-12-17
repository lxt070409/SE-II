package com.xilitai.adjudication.vo;

/**
 * 首轮命题定稿前的区间完整性检查问题项（UC-16 前置校验）。
 *
 * @param charStart 区间起点（含）
 * @param charEnd   区间终点（不含）
 * @param problem   MISSING 该统一切分区间没有候选命题；DUPLICATE 同一区间有多条候选命题；
 *                  UNMATCHED 候选命题的区间不等于任何已发布统一切分区间
 */
public record IntervalIssueVO(int charStart, int charEnd, String problem) {
}
