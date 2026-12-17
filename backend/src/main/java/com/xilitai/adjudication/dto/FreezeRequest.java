package com.xilitai.adjudication.dto;

import jakarta.validation.constraints.Size;

/**
 * 最终定稿冻结请求体（UC-16）。请求体可省略，等价于两个字段都不传。
 *
 * @param createStandardAnswer 冻结时一并生成标准答案版本，缺省 false
 * @param comment              定稿备注，可空
 */
public record FreezeRequest(Boolean createStandardAnswer,
                            @Size(max = 500) String comment) {
}
