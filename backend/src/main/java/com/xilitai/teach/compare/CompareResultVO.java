package com.xilitai.teach.compare;

import java.util.List;

/**
 * 比对结果视图对象（D 域，设计说明书 8.4）。
 *
 * <p>承载学生作答与标准答案的逐条比对结论：命题类五类（一致/漏标/多标/标签不一致/范围不一致），
 * 关系类四类（缺失/多余/类型不同/方向相反）单列，另有得分与统计条数。</p>
 *
 * @param matched   匹配（一致）的条目编号
 * @param missing   缺失（标准答案有、作答无）的条目编号
 * @param extra     多余（作答有、标准答案无）的条目编号
 * @param propItems 命题类逐条比对结论
 * @param relItems  关系类逐条比对结论
 * @param score     归一化得分，0~100
 */
public record CompareResultVO(
        List<String> matched,
        List<String> missing,
        List<String> extra,
        List<PropCompareItem> propItems,
        List<RelCompareItem> relItems,
        double score) {

    public CompareResultVO {
        matched = matched == null ? List.of() : List.copyOf(matched);
        missing = missing == null ? List.of() : List.copyOf(missing);
        extra = extra == null ? List.of() : List.copyOf(extra);
        propItems = propItems == null ? List.of() : List.copyOf(propItems);
        relItems = relItems == null ? List.of() : List.copyOf(relItems);
    }

    /**
     * 命题类比对结论。answerRef 对应作答条目序号（漏标为空），keyRef 对应标准答案序号（多标为空）。
     */
    public record PropCompareItem(
            String answerRef,
            String keyRef,
            String conclusion,
            String explanationRef) {
    }

    /**
     * 关系类比对结论。conclusion 取 RM/RX/RT/RR。
     */
    public record RelCompareItem(
            String answerRef,
            String keyRef,
            String conclusion) {
    }
}
