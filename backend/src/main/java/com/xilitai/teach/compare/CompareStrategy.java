package com.xilitai.teach.compare;

import java.util.List;

/**
 * 内容比对策略接口（D 域，设计说明书 8.4）。
 *
 * <p>D 负责定义本接口与默认实现，B（标注域）与 C（裁定域）复用同一策略族做版本差异高亮，
 * 避免维护两套比对算法。</p>
 *
 * <p>入参与出参均以「归一化条目」表示，与底层存储解耦：
 * 命题条目按 (seqNo, span, l1, l2) 表达，关系条目按 (seqNo, type, from, to) 表达。</p>
 */
public interface CompareStrategy {

    /**
     * 比对学生作答与标准答案。
     *
     * @param studentContent 学生作答的归一化条目（命题 + 关系）
     * @param answerContent  标准答案的归一化条目（命题 + 关系）
     * @return 比对结果（匹配项 / 缺失项 / 差异项 / 得分）
     */
    CompareResultVO compare(NormalizedContent studentContent, NormalizedContent answerContent);

    /**
     * 归一化内容：一次比对的两侧输入。
     */
    record NormalizedContent(
            List<NormProposition> propositions,
            List<NormRelation> relations) {
    }

    /**
     * 归一化命题：序号 + 字符范围 + 两级标签。
     */
    record NormProposition(
            int seqNo,
            int charStart,
            int charEnd,
            String labelL1,
            String labelL2) {
    }

    /**
     * 归一化关系：序号 + 类型 + 起点/终点命题序号。
     */
    record NormRelation(
            int seqNo,
            String relType,
            String fromSeq,
            String toSeq) {
    }
}
