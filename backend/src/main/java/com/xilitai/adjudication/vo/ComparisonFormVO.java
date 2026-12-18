package com.xilitai.adjudication.vo;

/**
 * 某个版本在某个条目上的取值（UC-13，C 域）。
 *
 * @param versionId    版本标识，对应 ComparisonVersionVO.versionId
 * @param present      该版本是否存在这个条目
 * @param text         命题文本，仅命题轮
 * @param labelCode    要素类型编码（GM 有子类型时取子类型码），仅命题轮
 * @param relationType 关系类型 S/A/J/M/I，仅关系轮
 * @param subjectKey   起点命题键，仅关系轮的有向关系
 * @param objectKey    终点命题键，仅关系轮的有向关系
 * @param memberKeys   I 类关系成员键（规范排序）；仅关系轮的 I 类关系
 */
public record ComparisonFormVO(
        long versionId,
        boolean present,
        String text,
        String labelCode,
        String relationType,
        String subjectKey,
        String objectKey,
        java.util.List<String> memberKeys) {

    public ComparisonFormVO(long versionId, boolean present, String text, String labelCode,
                            String relationType, String subjectKey, String objectKey) {
        this(versionId, present, text, labelCode, relationType, subjectKey, objectKey, null);
    }
}
