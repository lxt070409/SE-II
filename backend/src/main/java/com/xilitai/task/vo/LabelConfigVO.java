package com.xilitai.task.vo;

import com.xilitai.task.model.LabelConfig;

import java.util.List;

public record LabelConfigVO(Long taskId, String guideVersion, boolean frozen, List<LabelItemVO> labels) {

    public static LabelItemVO from(LabelConfig label) {
        return new LabelItemVO(label.getCode(), label.getDisplayName(), label.getLevel(),
                label.getParentCode(), label.getCategory(), label.getSortNo());
    }

    public record LabelItemVO(String code, String displayName, Integer level, String parentCode,
                              String category, Integer sortNo) {
    }
}