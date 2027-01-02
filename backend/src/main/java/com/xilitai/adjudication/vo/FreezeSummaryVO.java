package com.xilitai.adjudication.vo;

import java.time.LocalDateTime;

/**
 * 已冻结文书的快照元数据摘要（随比对结果一并返回，供前端在重新进入冻结文书时还原冻结面板）。
 *
 * <p>与 {@link FreezeVO}（冻结当次写接口的完整响应）不同，本摘要只承载
 * {@code res_freeze_snapshot} 表中已落库的字段，命题/关系数由快照 payload JSON
 * 的长度直接推导，从而让「刷新后重新进入已冻结文书」也能完整展示冻结面板，
 * 而非退化为「服务端当前状态为…」的降级文案。</p>
 *
 * @param freezeId         快照编号（res_freeze_snapshot.freeze_id）
 * @param snapshotHash     快照内容 SHA-256（payload_hash）
 * @param propositionCount 定稿命题数
 * @param relationCount    定稿关系数
 * @param frozenAt         冻结时间
 * @param taskStatus       所属任务当前状态
 */
public record FreezeSummaryVO(long freezeId, String snapshotHash,
                              int propositionCount, int relationCount,
                              LocalDateTime frozenAt, String taskStatus) {
}
