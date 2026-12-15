package com.xilitai.adjudication.vo;

import java.time.LocalDateTime;

/**
 * 裁定提交结果（UC-14 / UC-15，C 域，设计说明书 7.4）。
 *
 * @param docId         文书 ID
 * @param round         本次裁定所属轮次（1 命题轮 / 2 关系轮）
 * @param itemType      条目类型 PROPOSITION / RELATION
 * @param decidedCount  本轮分歧条目中已裁定的数量
 * @param remainingCount 本轮分歧条目中尚未裁定的数量
 * @param allDecided    两轮分歧条目均已裁定，可进入 UC-16 冻结
 * @param updatedAt     本次裁定写入时间
 */
public record AdjudicationRoundVO(
        long docId,
        int round,
        String itemType,
        int decidedCount,
        int remainingCount,
        boolean allDecided,
        LocalDateTime updatedAt) {
}
