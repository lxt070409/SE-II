package com.xilitai.teach;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.util.List;

/**
 * 作答请求对象（D 域，UC-21）。
 */
public final class AnswerRequest {

    private AnswerRequest() {
    }

    /** 保存/提交作答请求。 */
    public record SubmitAnswer(
            List<@Valid AnswerItem> items) {
    }

    /** 作答条目（命题 P / 关系 R）。 */
    public record AnswerItem(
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
            String toSeq) {
    }
}
