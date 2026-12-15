package com.xilitai.adjudication.vo;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 文书比对结果（UC-13 比对多版本标注，C 域，设计说明书 7.3）。
 *
 * @param docId     文书 ID
 * @param docNo     文书编号，取自 res_document.case_no
 * @param round     本次比对对应的裁定轮次（1 命题轮 / 2 关系轮）
 * @param versions  参与比对的标注版本，按提交时间升序
 * @param items     条目集合；includeUnchanged=false 时只含分歧条目
 * @param summary   条目统计
 * @param computedAt 比对计算时间
 */
public record ComparisonVO(
        long docId,
        String docNo,
        int round,
        List<ComparisonVersionVO> versions,
        List<ComparisonItemVO> items,
        ComparisonSummaryVO summary,
        LocalDateTime computedAt) {

    public ComparisonVO {
        versions = versions == null ? List.of() : List.copyOf(versions);
        items = items == null ? List.of() : List.copyOf(items);
    }
}
