package com.xilitai.user.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

public final class UserRequests {

    private UserRequests() {
    }

    public record Create(
            @NotBlank @Size(min = 3, max = 64) String loginName,
            @NotBlank @Size(max = 64) String displayName,
            @NotBlank @Pattern(regexp = "[ANJTS]") String userType,
            @NotEmpty List<@NotBlank String> roleCodes,
            @Size(min = 8, max = 64) String initialPassword) {
    }

    public record Status(
            @NotBlank @Pattern(regexp = "ACTIVE|DISABLED") String status,
            @Size(max = 500) String reason) {
    }
}