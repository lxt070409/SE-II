package com.xilitai.adjudication.vo;

import java.time.LocalDateTime;

/**
 * 参与比对的一个标注版本（UC-13，C 域）。
 *
 * @param versionId    版本标识，取有效提交的 submissionId，供裁定 SELECT_VERSION 回传
 * @param annotatorId  标注员 ID
 * @param annotatorName 标注员显示名
 * @param round        该版本所属轮次（1 命题轮 / 2 关系轮）
 * @param submittedAt  提交时间
 */
public record ComparisonVersionVO(
        long versionId,
        long annotatorId,
        String annotatorName,
        int round,
        LocalDateTime submittedAt) {
}
