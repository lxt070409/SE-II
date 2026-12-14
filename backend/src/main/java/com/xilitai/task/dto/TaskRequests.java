package com.xilitai.task.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;
import java.util.List;

public final class TaskRequests {

    private TaskRequests() {
    }

    public record Create(
            @NotBlank @Size(max = 200) String title,
            @NotBlank @Size(max = 200) String cause,
            @Size(max = 2000) String description,
            @NotBlank @Size(max = 32) String guideVersion,
            LocalDateTime startAt,
            LocalDateTime endAt) {
    }

    public record Update(
            @Size(max = 200) String title,
            @Size(max = 200) String cause,
            @Size(max = 2000) String description,
            LocalDateTime startAt,
            LocalDateTime endAt) {
    }

    public record ExtractConfirm(
            @NotNull @Min(0) Integer charStart,
            @NotNull @Min(1) Integer charEnd,
            String text,
            @Size(max = 500) String note) {
    }

    public record LabelItem(
            @NotBlank @Size(max = 32) String code,
            @NotBlank @Size(max = 64) String displayName,
            @NotNull @Min(1) @Max(2) Integer level,
            @Size(max = 32) String parentCode,
            @NotBlank String category,
            Integer sortNo) {
    }

    public record LabelRequest(
            @NotBlank @Size(max = 32) String guideVersion,
            @NotEmpty @Valid List<LabelItem> labels) {
    }

    public record AssignmentItem(
            @NotNull Long docId,
            @NotNull @Size(min = 2, max = 5) List<Long> annotatorIds,
            @NotNull Long adjudicatorId) {
    }

    public record AssignmentBatch(@NotEmpty @Valid List<AssignmentItem> assignments) {
    }

    public record AssignmentUpdate(
            @NotNull Long assigneeId,
            String assignmentRole) {
    }

    public record ImportText(
            @NotBlank String text,
            @Size(max = 100) String caseNo,
            @Size(max = 200) String cause,
            @Size(max = 200) String court,
            @Size(max = 50) String docVersion) {
    }
}