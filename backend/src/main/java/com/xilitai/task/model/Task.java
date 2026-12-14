package com.xilitai.task.model;

import java.time.LocalDateTime;

public class Task {
    private Long taskId;
    private String taskNo;
    private String title;
    private String cause;
    private String description;
    private String status;
    private String guideVersion;
    private String labelSnapshot;
    private LocalDateTime startAt;
    private LocalDateTime endAt;
    private LocalDateTime publishedAt;
    private Long createdBy;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private Integer documentCount;
    private Integer confirmedDocumentCount;
    private Integer annotatorCount;

    public Long getTaskId() { return taskId; }
    public void setTaskId(Long taskId) { this.taskId = taskId; }
    public String getTaskNo() { return taskNo; }
    public void setTaskNo(String taskNo) { this.taskNo = taskNo; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getCause() { return cause; }
    public void setCause(String cause) { this.cause = cause; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getGuideVersion() { return guideVersion; }
    public void setGuideVersion(String guideVersion) { this.guideVersion = guideVersion; }
    public String getLabelSnapshot() { return labelSnapshot; }
    public void setLabelSnapshot(String labelSnapshot) { this.labelSnapshot = labelSnapshot; }
    public LocalDateTime getStartAt() { return startAt; }
    public void setStartAt(LocalDateTime startAt) { this.startAt = startAt; }
    public LocalDateTime getEndAt() { return endAt; }
    public void setEndAt(LocalDateTime endAt) { this.endAt = endAt; }
    public LocalDateTime getPublishedAt() { return publishedAt; }
    public void setPublishedAt(LocalDateTime publishedAt) { this.publishedAt = publishedAt; }
    public Long getCreatedBy() { return createdBy; }
    public void setCreatedBy(Long createdBy) { this.createdBy = createdBy; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
    public Integer getDocumentCount() { return documentCount; }
    public void setDocumentCount(Integer documentCount) { this.documentCount = documentCount; }
    public Integer getConfirmedDocumentCount() { return confirmedDocumentCount; }
    public void setConfirmedDocumentCount(Integer confirmedDocumentCount) { this.confirmedDocumentCount = confirmedDocumentCount; }
    public Integer getAnnotatorCount() { return annotatorCount; }
    public void setAnnotatorCount(Integer annotatorCount) { this.annotatorCount = annotatorCount; }
}