package com.xilitai.adjudication.vo;

import java.time.LocalDateTime;

/**
 * 最终定稿冻结结果（UC-16，operationId: adjudication.freeze）。
 *
 * @param freezeId         res_freeze_snapshot 主键
 * @param docId            文书 ID
 * @param round            定稿轮次（最终冻结完成时为 2）
 * @param snapshotHash     快照内容 SHA-256，用于校验不可变
 * @param propositionCount 定稿命题数
 * @param relationCount    定稿关系数
 * @param frozenAt         冻结时间
 * @param taskStatus       任务当前状态
 */
public record FreezeVO(long freezeId, long docId, int round, String snapshotHash,
                       int propositionCount, int relationCount, LocalDateTime frozenAt,
                       String taskStatus) {
}
