package com.xilitai.export.vo;

import java.util.List;
import java.util.Map;

/**
 * 一条质量统计（UC-18）。一致率取 0~1，保留两位小数；样本量不足时仍给出数值，
 * 同时 comparable=false 供界面提示「样本不足，参考性有限」。
 *
 * @param docId                文书维度 / 标注员维度时的文书 ID；任务维度为 null
 * @param annotatorIds         参与该条统计的标注员 ID
 * @param propositionAgreement 命题一致率
 * @param relationAgreement    关系一致率
 * @param itemAgreement        命题与关系合并口径的一致率
 * @param sampleSize                参与统计的条目总数
 * @param comparable                样本量不少于配置阈值（默认 5）时为 true
 * @param submittedVersionCount     该对象下已提交的有效版本数（命题轮 + 关系轮）
 * @param completelyConsistent      两轮均至少有两个版本且全部条目无分歧
 * @param adjudicationStatus        裁定状态；统计对象均为已冻结文书，固定为 FROZEN
 * @param conflictByLabel           命题分歧按一级标签分组的条目数
 * @param conflictByRelationType    关系分歧按关系类型分组的条目数
 * @param annotationCount           标注员维度：该标注员提交的条目数；其他维度为 null
 * @param adoptedCount              标注员维度：该标注员提交且无分歧（自动采纳）的条目数
 * @param adoptionRate              标注员维度：adoptedCount / annotationCount
 * @param adjudicationCompletionRate 裁定完成率：已落库裁定的分歧条目数 / 分歧条目总数；无分歧为 1
 * @param averageProcessingMinutes  平均处理耗时（分钟）：最早提交时间到文书冻结时间
 */
public record QualityStatItemVO(Long docId, List<Long> annotatorIds, Double propositionAgreement,
                                Double relationAgreement, Double itemAgreement, int sampleSize,
                                boolean comparable, Integer submittedVersionCount,
                                Boolean completelyConsistent, String adjudicationStatus,
                                Map<String, Integer> conflictByLabel,
                                Map<String, Integer> conflictByRelationType,
                                Integer annotationCount, Integer adoptedCount, Double adoptionRate,
                                Double adjudicationCompletionRate, Double averageProcessingMinutes) {
}
