package com.xilitai.adjudication.vo;

import java.util.List;

/**
 * 首轮命题定稿前的区间完整性检查（UC-16，设计说明书 7.6）。
 *
 * <p>把「无分歧自动采纳 + 已落库的命题轮裁定」结算成候选最终命题集，再与已发布统一切分区间比对：
 * 每个统一切分区间恰好对应一条候选命题时 complete=true。complete 仅表示区间完整，
 * 不代表可以跳过人工确认。</p>
 *
 * @param complete        区间是否完整
 * @param segmentCount    已发布统一切分的区间数
 * @param propositionCount 当前候选最终命题数
 * @param issues          不一致的区间（按区间起点升序）
 */
public record IntervalCheckVO(boolean complete, int segmentCount, int propositionCount,
                              List<IntervalIssueVO> issues) {

    public IntervalCheckVO {
        issues = issues == null ? List.of() : List.copyOf(issues);
    }
}
