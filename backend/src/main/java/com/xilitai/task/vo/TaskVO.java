package com.xilitai.task.vo;

import com.xilitai.task.model.Task;

import java.time.LocalDateTime;

public record TaskVO(
        Long taskId,
        String taskNo,
        String title,
        String cause,
        String description,
        String status,
        String guideVersion,
        Integer documentCount,
        Integer confirmedDocumentCount,
        Integer annotatorCount,
        LocalDateTime startAt,
        LocalDateTime endAt,
        LocalDateTime createdAt,
        LocalDateTime publishedAt) {

    public static TaskVO from(Task task) {
        return new TaskVO(task.getTaskId(), task.getTaskNo(), task.getTitle(), task.getCause(),
                task.getDescription(), task.getStatus(), task.getGuideVersion(),
                task.getDocumentCount() == null ? 0 : task.getDocumentCount(),
                task.getConfirmedDocumentCount() == null ? 0 : task.getConfirmedDocumentCount(),
                task.getAnnotatorCount() == null ? 0 : task.getAnnotatorCount(),
                task.getStartAt(), task.getEndAt(), task.getCreatedAt(), task.getPublishedAt());
    }
}