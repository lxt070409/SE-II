package com.xilitai.common.web;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * 统一响应包：{code, message, data}。
 * code=0 表示成功；非 0 为业务错误码（见 ErrorCode）。
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record ApiResponse<T>(int code, String message, T data) {

    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(0, "成功", data);
    }

    public static ApiResponse<Void> ok() {
        return new ApiResponse<>(0, "成功", null);
    }

    public static <T> ApiResponse<T> fail(ErrorCode errorCode) {
        return fail(errorCode, errorCode.getMessage());
    }

    public static <T> ApiResponse<T> fail(ErrorCode errorCode, String message) {
        return new ApiResponse<>(errorCode.getCode(), message, null);
    }
}
