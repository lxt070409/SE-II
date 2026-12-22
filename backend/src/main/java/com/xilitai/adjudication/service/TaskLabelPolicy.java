package com.xilitai.adjudication.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xilitai.common.web.BusinessException;
import com.xilitai.common.web.ErrorCode;

import java.util.HashMap;
import java.util.Map;

/**
 * 命题标签校验策略：以任务发布时的标签快照为唯一事实源（UC-14、UC-16）。
 *
 * <p>GM 必须落到二级标签，SM-C 视为 SM 的二级标签；一级标签原样保留，
 * 二级标签拆为 label_l1 + label_l2。非法标签统一返回 400 业务错误。</p>
 */
public final class TaskLabelPolicy {

    private static final ObjectMapper JSON = new ObjectMapper();

    private record LabelDef(String code, int level, String parentCode) {
    }

    private final Map<String, LabelDef> labels;

    private TaskLabelPolicy(Map<String, LabelDef> labels) {
        this.labels = labels;
    }

    /** 解析任务标签快照 JSON；labels 明细优先，codes 列表兜底推断层级。 */
    public static TaskLabelPolicy fromSnapshot(String snapshotJson) {
        if (snapshotJson == null || snapshotJson.isBlank()) {
            throw invalid("任务标签快照缺失");
        }
        try {
            JsonNode root = JSON.readTree(snapshotJson);
            Map<String, LabelDef> labels = new HashMap<>();
            JsonNode detail = root.path("labels");
            if (detail.isArray() && !detail.isEmpty()) {
                for (JsonNode node : detail) {
                    String code = text(node, "code");
                    if (code == null) {
                        continue;
                    }
                    int level = node.has("level") ? node.path("level").asInt(1) : 1;
                    String parent = text(node, "parentCode");
                    labels.put(code, new LabelDef(code, level, parent));
                }
            } else {
                JsonNode codes = root.path("codes");
                if (codes.isArray()) {
                    for (JsonNode codeNode : codes) {
                        String code = codeNode.isNull() ? null : codeNode.asText();
                        if (code == null || code.isBlank()) {
                            continue;
                        }
                        if (code.startsWith("GM-")) {
                            labels.put(code, new LabelDef(code, 2, "GM"));
                        } else if ("SM-C".equals(code)) {
                            labels.put(code, new LabelDef(code, 2, "SM"));
                        } else {
                            labels.put(code, new LabelDef(code, 1, null));
                        }
                    }
                }
            }
            if (labels.isEmpty()) {
                throw invalid("任务标签快照为空");
            }
            return new TaskLabelPolicy(labels);
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw invalid("任务标签快照无法解析");
        }
    }

    /** 校验并返回规范化后的完整标签码（二级优先，一级原样）。 */
    public String normalizeFinalLabel(String rawCode) {
        String[] parts = resolveFinalLabel(rawCode);
        return parts[1] != null ? parts[1] : parts[0];
    }

    /** 校验最终标签并拆成 [label_l1, label_l2]。 */
    public String[] resolveFinalLabel(String rawCode) {
        String code = rawCode == null ? null : rawCode.trim();
        if (code == null || code.isEmpty()) {
            throw invalid("定稿命题缺少标签");
        }
        LabelDef def = labels.get(code);
        if (def == null) {
            throw invalid("命题标签不在任务标签快照中：" + code);
        }
        if (def.level() == 2) {
            String parent = def.parentCode();
            LabelDef parentDef = parent == null ? null : labels.get(parent);
            if (parentDef == null || parentDef.level() != 1) {
                throw invalid("二级标签缺少一级父标签：" + code);
            }
            return new String[]{parent, code};
        }
        if ("GM".equals(code)) {
            throw invalid("GM 必须选择二级标签");
        }
        return new String[]{code, null};
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        String text = value.asText();
        return text == null || text.isBlank() ? null : text.trim();
    }

    private static BusinessException invalid(String message) {
        return new BusinessException(ErrorCode.VALIDATION_ERROR, "命题标签不合法：" + message);
    }
}
