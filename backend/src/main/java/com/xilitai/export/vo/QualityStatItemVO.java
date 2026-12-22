package com.xilitai.export.vo;

import java.util.List;

/**
 * 一条质量统计（UC-18）。一致率取 0~1，保留两位小数；样本量不足时百分比字段为 null。
 *
 * @param docId                文书维度 / 标注员维度时的文书 ID；任务维度为 null
 * @param annotatorIds         参与该条统计的标注员 ID
 * @param propositionAgreement 命题一致率
 * @param relationAgreement    关系一致率
 * @param itemAgreement        命题与关系合并口径的一致率
 * @param sampleSize           参与统计的条目总数
 * @param comparable           样本量不少于 10 时为 true
 */
public record QualityStatItemVO(Long docId, List<Long> annotatorIds, Double propositionAgreement,
                                Double relationAgreement, Double itemAgreement, int sampleSize,
                                boolean comparable) {
}
