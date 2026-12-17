package com.xilitai.adjudication.vo;

import java.time.LocalDateTime;

/**
 * 首轮命题定稿结果（UC-16 的第一阶段：命题轮定稿并开启关系轮）。
 *
 * @param docId             文书 ID
 * @param propSetVersionId  本轮定稿生成的 res_prop_set_version 主键
 * @param propositionCount  定稿命题数
 * @param frozenAt          定稿时间
 */
public record PropositionFreezeVO(long docId, long propSetVersionId, int propositionCount,
                                  LocalDateTime frozenAt) {
}
