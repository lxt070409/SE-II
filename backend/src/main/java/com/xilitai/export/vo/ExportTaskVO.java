package com.xilitai.export.vo;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 创建导出任务后的回执（UC-17，operationId: export.create / export.createBatch）。
 * 同步导出完成时 status 为 DONE；超过阈值异步打包时先返回 PENDING，随后通过 export.get 轮询。
 */
public record ExportTaskVO(long exportId, Long docId, Long taskId, String scope, String status,
                           List<String> formats, String fileName, LocalDateTime requestedAt) {
}
