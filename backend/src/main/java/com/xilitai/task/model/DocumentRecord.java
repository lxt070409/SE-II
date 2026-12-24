package com.xilitai.task.model;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public class DocumentRecord {
    private Long docId;
    private Long taskId;
    private String caseNo;
    private String cause;
    private String court;
    private String docVersion;
    private String textFingerprint;
    private String sourceFormat;
    private String rawFileName;
    private String rawFilePath;
    private Long fileSize;
    private String textSnapshot;
    private String extractStatus;
    private Integer charStart;
    private Integer charEnd;
    private BigDecimal extractConfidence;
    private String extractMessage;
    private LocalDateTime finalizedAt;
    /** 是否已定稿冻结（只读，来自 res_freeze_snapshot 是否存在）。 */
    private Boolean frozen;
    /** 定稿冻结时间（只读，来自 res_freeze_snapshot.frozen_at）。 */
    private LocalDateTime frozenAt;
    private Long createdBy;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public Long getDocId() { return docId; }
    public void setDocId(Long docId) { this.docId = docId; }
    public Long getTaskId() { return taskId; }
    public void setTaskId(Long taskId) { this.taskId = taskId; }
    public String getCaseNo() { return caseNo; }
    public void setCaseNo(String caseNo) { this.caseNo = caseNo; }
    public String getCause() { return cause; }
    public void setCause(String cause) { this.cause = cause; }
    public String getCourt() { return court; }
    public void setCourt(String court) { this.court = court; }
    public String getDocVersion() { return docVersion; }
    public void setDocVersion(String docVersion) { this.docVersion = docVersion; }
    public String getTextFingerprint() { return textFingerprint; }
    public void setTextFingerprint(String textFingerprint) { this.textFingerprint = textFingerprint; }
    public String getSourceFormat() { return sourceFormat; }
    public void setSourceFormat(String sourceFormat) { this.sourceFormat = sourceFormat; }
    public String getRawFileName() { return rawFileName; }
    public void setRawFileName(String rawFileName) { this.rawFileName = rawFileName; }
    public String getRawFilePath() { return rawFilePath; }
    public void setRawFilePath(String rawFilePath) { this.rawFilePath = rawFilePath; }
    public Long getFileSize() { return fileSize; }
    public void setFileSize(Long fileSize) { this.fileSize = fileSize; }
    public String getTextSnapshot() { return textSnapshot; }
    public void setTextSnapshot(String textSnapshot) { this.textSnapshot = textSnapshot; }
    public String getExtractStatus() { return extractStatus; }
    public void setExtractStatus(String extractStatus) { this.extractStatus = extractStatus; }
    public Integer getCharStart() { return charStart; }
    public void setCharStart(Integer charStart) { this.charStart = charStart; }
    public Integer getCharEnd() { return charEnd; }
    public void setCharEnd(Integer charEnd) { this.charEnd = charEnd; }
    public BigDecimal getExtractConfidence() { return extractConfidence; }
    public void setExtractConfidence(BigDecimal extractConfidence) { this.extractConfidence = extractConfidence; }
    public String getExtractMessage() { return extractMessage; }
    public void setExtractMessage(String extractMessage) { this.extractMessage = extractMessage; }
    public LocalDateTime getFinalizedAt() { return finalizedAt; }
    public void setFinalizedAt(LocalDateTime finalizedAt) { this.finalizedAt = finalizedAt; }
    public Boolean getFrozen() { return frozen; }
    public void setFrozen(Boolean frozen) { this.frozen = frozen; }
    public LocalDateTime getFrozenAt() { return frozenAt; }
    public void setFrozenAt(LocalDateTime frozenAt) { this.frozenAt = frozenAt; }
    public Long getCreatedBy() { return createdBy; }
    public void setCreatedBy(Long createdBy) { this.createdBy = createdBy; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
