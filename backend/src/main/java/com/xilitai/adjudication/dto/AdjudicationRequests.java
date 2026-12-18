package com.xilitai.adjudication.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 裁定域请求体（C 域，UC-14 / UC-15，设计说明书 7.4）。
 */
public final class AdjudicationRequests {

    private AdjudicationRequests() {
    }

    /**
     * 提交裁定：命题轮与关系轮复用，用 itemType 区分。
     *
     * @param itemType      条目类型 PROPOSITION（命题轮）/ RELATION（关系轮）
     * @param expectedRound 乐观锁；与当前轮次不符返回 409
     * @param decisions     至少一条裁定结论
     */
    public record Decide(
            @NotNull ItemType itemType,
            @Min(1) Integer expectedRound,
            @NotNull @Size(min = 1, max = 200) @Valid List<DecisionItem> decisions) {
    }

    /**
     * 单条裁定结论。
     *
     * @param itemKey        条目键，取自比对结果 ComparisonItemVO.itemKey
     * @param decision       SELECT_VERSION / MERGE / CREATE_NEW / EXCLUDE
     * @param sourceVersionId SELECT_VERSION 时必填，取自 ComparisonVersionVO.versionId
     * @param mergedText     MERGE 时必填，合并后的命题文本
     * @param labelCode      命题的要素类型编码（含 GM 子类型）
     * @param relationType   关系轮必填（CREATE_NEW）
     * @param subjectKey     关系轮必填（CREATE_NEW），起点命题键
     * @param objectKey      关系轮必填（CREATE_NEW），终点命题键
     * @param memberKeys     I 类关系成员键（至少两个、互不重复）；仅 I 类关系使用
     * @param comment        备注；EXCLUDE 时必填剔除原因
     */
    public record DecisionItem(
            @NotBlank @Size(max = 64) String itemKey,
            @NotNull Decision decision,
            Long sourceVersionId,
            @Size(max = 500) String mergedText,
            @Size(max = 8) String labelCode,
            RelationType relationType,
             @Size(max = 32) String subjectKey,
             @Size(max = 32) String objectKey,
             @Size(max = 500) String comment,
             List<@Size(max = 32) String> memberKeys) {

         public DecisionItem(String itemKey, Decision decision, Long sourceVersionId, String mergedText,
                             String labelCode, RelationType relationType, String subjectKey, String objectKey,
                             String comment) {
             this(itemKey, decision, sourceVersionId, mergedText, labelCode, relationType, subjectKey,
                     objectKey, comment, null);
         }
     }

    /** 条目类型，对应裁定轮次：PROPOSITION=1、RELATION=2。 */
    public enum ItemType {
        PROPOSITION,
        RELATION
    }

    /** 裁定结论（设计说明书 7.4）。 */
    public enum Decision {
        SELECT_VERSION,
        MERGE,
        CREATE_NEW,
        EXCLUDE
    }

    /** 关系类型，对应指南 v1.2：S/A/J/M 为有向关系，I 为无向同一关系。 */
    public enum RelationType {
        S,
        A,
        J,
        M,
        I
    }
}
