package com.xilitai.adjudication.vo;

import java.util.List;

/**
 * 比对条目（UC-13，C 域）。系统只按内容对齐条目，不判定哪一版正确。
 *
 * @param itemKey  条目键；命题轮为命题序号（缺省回退到条目标识），关系轮为关系标识
 * @param itemType 条目类型：PROPOSITION / RELATION
 * @param conflict 各版本取值不完全一致，或只有部分版本存在该条目时为 true
 * @param forms    按 versions 顺序给出每个版本的取值，缺该条目时 present=false
 */
public record ComparisonItemVO(
        String itemKey,
        String itemType,
        boolean conflict,
        List<ComparisonFormVO> forms) {

    public ComparisonItemVO {
        forms = forms == null ? List.of() : List.copyOf(forms);
    }
}
