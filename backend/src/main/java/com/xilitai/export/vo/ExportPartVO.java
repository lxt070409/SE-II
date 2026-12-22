package com.xilitai.export.vo;

/**
 * 批量导出分片下载信息（单个 ZIP 超过 500MB 时拆分）。
 */
public record ExportPartVO(int partNo, String fileName, Long fileSize, String sha256, String fileUrl) {
}
