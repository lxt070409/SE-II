package com.xilitai.common.web;

import org.springframework.http.HttpStatus;

/**
 * 全局错误码。
 * 分段：10xx 认证 / 20xx 任务与资源 / 30xx 标注 / 40xx 裁定 / 50xx 教学 / 90xx 通用。
 * 当前为已落地的完整错误码集合（52 个），与 contracts/openapi.yaml 及前端文案表保持一致。
 */
public enum ErrorCode {

    SUCCESS(0, HttpStatus.OK, "成功"),

    // 10xx 认证与权限
    UNAUTHORIZED(1001, HttpStatus.UNAUTHORIZED, "未认证或会话已过期"),
    FORBIDDEN(1002, HttpStatus.FORBIDDEN, "无权限执行该操作"),
    TOKEN_EXPIRED(1003, HttpStatus.UNAUTHORIZED, "登录已过期，请重新登录"),
    LOGIN_FAILED(1004, HttpStatus.UNAUTHORIZED, "登录失败"),
    ACCOUNT_LOCKED(1005, HttpStatus.LOCKED, "账号已锁定，请稍后再试"),

    // 20xx 任务与资源（A 域）
    TASK_NOT_FOUND(2001, HttpStatus.NOT_FOUND, "任务不存在"),
    TASK_STATUS_INVALID(2002, HttpStatus.CONFLICT, "任务状态不允许该操作"),
    TASK_CONFIG_INCOMPLETE(2003, HttpStatus.BAD_REQUEST, "任务配置不完整"),
    DOCUMENT_NOT_FOUND(2004, HttpStatus.NOT_FOUND, "文书不存在"),
    EXTRACT_NOT_CONFIRMED(2005, HttpStatus.CONFLICT, "文书提取尚未确认"),
    EXTRACT_RANGE_INVALID(2006, HttpStatus.BAD_REQUEST, "提取范围无效"),
    LABEL_CONFIG_INVALID(2007, HttpStatus.BAD_REQUEST, "标签配置无效"),
    ASSIGNMENT_INVALID(2008, HttpStatus.BAD_REQUEST, "分配无效"),
    USER_NOT_FOUND(2009, HttpStatus.NOT_FOUND, "用户不存在"),
    CLASS_NOT_FOUND(2010, HttpStatus.NOT_FOUND, "班级不存在"),
    DUPLICATE_LOGIN_NAME(2011, HttpStatus.CONFLICT, "登录名已存在"),
    DOCUMENT_PARSE_FAILED(2012, HttpStatus.UNPROCESSABLE_ENTITY, "文书解析失败"),
    TASK_NO_GENERATE_FAILED(2013, HttpStatus.INTERNAL_SERVER_ERROR, "任务号生成失败"),
    UNSUPPORTED_FILE_TYPE(2014, HttpStatus.BAD_REQUEST, "不支持的文书文件类型"),
    FILE_TOO_LARGE(2015, HttpStatus.PAYLOAD_TOO_LARGE, "文件超过大小限制"),
    DUPLICATE_DOCUMENT(2016, HttpStatus.CONFLICT, "同一任务已存在相同案号与版本的文书"),
    ROLE_INVALID(2017, HttpStatus.BAD_REQUEST, "用户角色不合法"),
    ASSIGNMENT_ROLE_MISMATCH(2018, HttpStatus.BAD_REQUEST, "被分配人不具备对应角色"),
    CLASS_MEMBER_NOT_FOUND(2019, HttpStatus.NOT_FOUND, "班级成员不存在"),
    LABEL_CONFIG_FROZEN(2020, HttpStatus.CONFLICT, "任务已发布，标签配置不可修改"),
    EXTRACT_TEXT_EMPTY(2021, HttpStatus.BAD_REQUEST, "文书正文不能为空"),
    CLASS_TEACHER_INVALID(2022, HttpStatus.BAD_REQUEST, "班级负责教师不存在或不具备教师角色"),
    CLASS_MEMBER_ROLE_INVALID(2023, HttpStatus.BAD_REQUEST, "被添加用户不具备学生角色"),
    ASSIGNMENT_NOT_FOUND(2024, HttpStatus.NOT_FOUND, "分配不存在"),

    // 30xx 标注域
    ANNOTATION_VERSION_CONFLICT(3001, HttpStatus.CONFLICT, "版本已更新，请刷新"),
    ANNOTATION_CYCLE(3002, HttpStatus.BAD_REQUEST, "关系存在循环"),
    ANNOTATION_RANGE_INVALID(3003, HttpStatus.BAD_REQUEST, "切分范围无效"),
    ANNOTATION_SUBMISSION_INVALID(3004, HttpStatus.BAD_REQUEST, "提交校验未通过"),
    ANNOTATION_UNAVAILABLE(3005, HttpStatus.NOT_IMPLEMENTED, "标注域业务服务尚未开放"),

    // 40xx 裁定（C 域）
    ADJUDICATION_NOT_FOUND(4001, HttpStatus.NOT_FOUND, "裁定不存在"),
    ADJUDICATION_STATUS_INVALID(4002, HttpStatus.CONFLICT, "裁定状态不允许该操作"),

    // 50xx 教学（D 域；5001 练习未发布、5002 重复提交，承接设计说明书 8.5）
    EXERCISE_NOT_PUBLISHED(5001, HttpStatus.NOT_FOUND, "练习未发布"),
    DUPLICATE_SUBMIT(5002, HttpStatus.CONFLICT, "重复提交"),
    SAMPLE_NOT_FOUND(5003, HttpStatus.NOT_FOUND, "教学样例不存在"),
    SAMPLE_NOT_FROZEN(5004, HttpStatus.CONFLICT, "样例未固化，不可发布"),
    EXERCISE_NOT_FOUND(5005, HttpStatus.NOT_FOUND, "练习不存在"),
    EXERCISE_WINDOW_INVALID(5006, HttpStatus.BAD_REQUEST, "练习时间窗无效"),
    ANSWER_NOT_FOUND(5007, HttpStatus.NOT_FOUND, "作答不存在"),
    COMPARISON_NOT_READY(5008, HttpStatus.CONFLICT, "比对结果尚未生成"),
    FEEDBACK_NOT_OPEN(5009, HttpStatus.FORBIDDEN, "反馈尚未开放"),
    ATTEMPTS_EXHAUSTED(5010, HttpStatus.CONFLICT, "可重作次数已用尽"),

    // 90xx 通用
    INTERNAL_ERROR(9001, HttpStatus.INTERNAL_SERVER_ERROR, "服务器内部错误"),
    VALIDATION_ERROR(9002, HttpStatus.BAD_REQUEST, "请求参数校验失败"),
    NOT_FOUND(9003, HttpStatus.NOT_FOUND, "请求的资源不存在"),
    METHOD_NOT_ALLOWED(9004, HttpStatus.METHOD_NOT_ALLOWED, "请求方法不支持"),
    UNSUPPORTED_MEDIA_TYPE(9005, HttpStatus.UNSUPPORTED_MEDIA_TYPE, "不支持的 Content-Type"),
    DATABASE_ERROR(9006, HttpStatus.INTERNAL_SERVER_ERROR, "数据库操作失败");

    private final int code;
    private final HttpStatus httpStatus;
    private final String message;

    ErrorCode(int code, HttpStatus httpStatus, String message) {
        this.code = code;
        this.httpStatus = httpStatus;
        this.message = message;
    }

    public int getCode() {
        return code;
    }

    public HttpStatus getHttpStatus() {
        return httpStatus;
    }

    public String getMessage() {
        return message;
    }
}
