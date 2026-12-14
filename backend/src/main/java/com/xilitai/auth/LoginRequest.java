package com.xilitai.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 登录请求。多角色账号可指定本次进入角色（roleCode），未指定时按主身份默认。
 */
public record LoginRequest(
        @NotBlank(message = "登录名不能为空")
        @Size(max = 64, message = "登录名过长")
        String loginName,

        @NotBlank(message = "口令不能为空")
        @Size(min = 8, max = 64, message = "口令长度须为 8~64")
        String password,

        @Pattern(regexp = "ADMIN|ANNOTATOR|ADJUDICATOR|TEACHER|STUDENT", message = "角色码不合法")
        String roleCode) {
}
