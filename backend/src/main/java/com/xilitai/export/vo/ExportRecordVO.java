package com.xilitai.export.vo;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 导出记录（UC-17，operationId: export.get）。
 *
 * @param fileUrl DONE 时返回的下载地址（需携带 Bearer 令牌访问）
 */
public record ExportRecordVO(long exportId, Long docId, Long taskId, String scope, String status,
                             List<String> formats, String fileName, String fileUrl, Long fileSize,
                             String sha256, String failureReason, LocalDateTime exportedAt,
                             LocalDateTime expiresAt, List<ExportPartVO> parts) {
}
