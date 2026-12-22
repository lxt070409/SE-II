package com.xilitai.export.vo;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 创建导出任务后的回执（UC-17，operationId: export.create）。
 * 任务异步入队，回执中的 status 为 PENDING，随后通过 export.get 轮询。
 */
public record ExportTaskVO(long exportId, long docId, String status, List<String> formats,
                           String fileName, LocalDateTime requestedAt) {
}
