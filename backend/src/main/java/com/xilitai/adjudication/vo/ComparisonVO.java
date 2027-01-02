package com.xilitai.adjudication.vo;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 文书比对结果（UC-13 比对多版本标注，C 域，设计说明书 7.3）。
 *
 * @param docId          文书 ID
 * @param docNo          文书编号，取自 res_document.case_no
 * @param round          本次比对对应的裁定轮次（1 命题轮 / 2 关系轮）
 * @param stage          文书当前所处阶段：PROPOSITION_ADJUDICATION 命题轮裁定中 /
 *                       AWAITING_RELATION_SUBMISSION 命题已定稿、等待关系提交 /
 *                       RELATION_ADJUDICATION 关系轮裁定中 / FROZEN 已最终冻结
 * @param adjudicable    当前返回的这一轮是否仍允许裁定
 * @param remainingCount 本轮尚未裁定的分歧条目数（不可裁定时为 0）
 * @param intervalCheck  命题轮才有：首轮定稿前的区间完整性检查；关系轮为 null
 * @param versions       参与比对的标注版本，按提交时间升序
 * @param items          条目集合；includeUnchanged=false 时只含分歧条目
 * @param summary        条目统计
 * @param computedAt     比对计算时间
 * @param freeze         已冻结文书的快照元数据摘要；未冻结时为 null
 */
public record ComparisonVO(
        long docId,
        String docNo,
        int round,
        String stage,
        boolean adjudicable,
        int remainingCount,
        IntervalCheckVO intervalCheck,
        List<ComparisonVersionVO> versions,
        List<ComparisonItemVO> items,
        ComparisonSummaryVO summary,
        LocalDateTime computedAt,
        FreezeSummaryVO freeze) {

    public ComparisonVO {
        versions = versions == null ? List.of() : List.copyOf(versions);
        items = items == null ? List.of() : List.copyOf(items);
    }
}
