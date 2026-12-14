package com.xilitai.classes.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

public final class ClassRequests {

    private ClassRequests() {
    }

    public record Create(
            @NotBlank @Size(max = 100) String className,
            @NotNull Long teacherId,
            @Size(max = 32) String term,
            @Size(max = 500) String description) {
    }

    public record MemberAdd(@NotEmpty List<@NotNull Long> studentIds) {
    }

    public record MemberStatus(
            @NotBlank @Pattern(regexp = "ACTIVE|LEFT") String status) {
    }
}