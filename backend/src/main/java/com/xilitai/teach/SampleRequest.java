package com.xilitai.teach;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.List;

/**
 * 教学样例请求对象（D 域，UC-19）。
 */
public final class SampleRequest {

    private SampleRequest() {
    }

    /** 新建样例请求。 */
    public record CreateSample(
            @NotBlank(message = "样例名称不能为空") String sampleName,
            @NotBlank(message = "来源类型不能为空") String sourceType,
            Long sourceDocId,
            @NotBlank(message = "指南版本不能为空") String guideVersion,
            @NotBlank(message = "原文快照不能为空") String textSnapshot,
            List<SampleItem> items) {
    }

    /** 样例条目（命题 P / 关系 R）。 */
    public record SampleItem(
            @NotBlank(message = "条目类型不能为空") String itemType,
            @NotNull(message = "条目序号不能为空") Integer seqNo,
            Integer charStart,
            Integer charEnd,
            String labelL1,
            String labelL2,
            String relType,
            String fromSeq,
            String toSeq,
            String explanation) {
    }

    /** 固化版本请求。 */
    public record FreezeRequest(
            @NotBlank(message = "指南版本不能为空") String guideVersion) {
    }
}
