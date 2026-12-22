package com.xilitai.teach;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 教学样例请求对象（D 域，UC-19）。
 */
public final class SampleRequest {

    private SampleRequest() {
    }

    /** 新建样例请求。 */
    public record CreateSample(
            @NotBlank(message = "样例名称不能为空")
            @Size(max = 200, message = "样例名称长度不能超过 200 个字符") String sampleName,
            @NotBlank(message = "来源类型不能为空")
            @Pattern(regexp = "F|A", message = "来源类型须为 F 或 A") String sourceType,
            Long sourceDocId,
            @NotBlank(message = "指南版本不能为空") String guideVersion,
            @NotBlank(message = "原文快照不能为空") String textSnapshot,
            List<@Valid SampleItem> items) {
    }

    /** 样例条目（命题 P / 关系 R）。 */
    public record SampleItem(
            @NotBlank(message = "条目类型不能为空")
            @Pattern(regexp = "P|R", message = "条目类型须为 P 或 R") String itemType,
            @NotNull(message = "条目序号不能为空")
            @Min(value = 1, message = "条目序号须为正整数") Integer seqNo,
            Integer charStart,
            Integer charEnd,
            String labelL1,
            String labelL2,
            String relType,
            String fromSeq,
            String toSeq,
            String explanation) {
    }

    /** 从已冻结科研文书派生标准答案草稿（FZ-10）。 */
    public record FromFreeze(
            @NotBlank(message = "样例名称不能为空")
            @Size(max = 200, message = "样例名称长度不能超过 200 个字符") String sampleName,
            @NotNull(message = "文书 ID 不能为空") Long docId,
            @NotNull(message = "解释说明不能为空")
            List<@Valid Explanation> explanations) {
    }

    /** 一条冻结条目的解释说明。 */
    public record Explanation(
            @NotBlank(message = "条目类型不能为空")
            @Pattern(regexp = "P|R", message = "条目类型须为 P 或 R") String itemType,
            @NotNull(message = "条目序号不能为空")
            @Min(value = 1, message = "条目序号须为正整数") Integer seqNo,
            @NotBlank(message = "解释说明不能为空") String explanation) {
    }

    /** 固化版本请求。 */
    public record FreezeRequest(
            @NotBlank(message = "指南版本不能为空") String guideVersion) {
    }
}
