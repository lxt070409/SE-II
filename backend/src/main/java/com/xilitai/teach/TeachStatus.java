package com.xilitai.teach;

/**
 * 教学域状态码常量（D 域）。
 *
 * <p>对齐 C 在 schema v1 中定稿的 VARCHAR 状态枚举，避免 Service 层散落魔法字符串。
 * 各表状态口径见 {@code docs/decisions} 与 schema.sql 的 CHECK 约束。</p>
 */
public final class TeachStatus {

    private TeachStatus() {
    }

    // ---- 样例 tch_sample.status ----
    public static final String SAMPLE_DRAFT = "DRAFT";
    public static final String SAMPLE_PENDING_SOLIDIFY = "PENDING_SOLIDIFY";
    public static final String SAMPLE_SOLIDIFIED = "SOLIDIFIED";
    public static final String SAMPLE_ARCHIVED = "ARCHIVED";

    // ---- 练习 tch_exercise.status ----
    public static final String EXERCISE_DRAFT = "DRAFT";
    public static final String EXERCISE_PUBLISHED = "PUBLISHED";
    public static final String EXERCISE_WITHDRAWN = "WITHDRAWN";
    public static final String EXERCISE_CLOSED = "CLOSED";

    // ---- 练习对象 tch_exercise_target.status ----
    public static final String TARGET_PENDING = "PENDING";
    public static final String TARGET_SUBMITTED = "SUBMITTED";
    public static final String TARGET_CLOSED = "CLOSED";
    public static final String TARGET_FAILED = "FAILED";

    // ---- 作答 tch_answer.status ----
    public static final String ANSWER_DRAFT = "DRAFT";
    public static final String ANSWER_SUBMITTED = "SUBMITTED";
    public static final String ANSWER_TIMEOUT = "TIMEOUT";
    public static final String ANSWER_LOCKED = "LOCKED";
}
