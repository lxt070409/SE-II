package com.xilitai.teach.compare;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CompareStrategy 默认实现的比对正确性测试（D 域）。
 */
class DefaultCompareStrategyTest {

    private final CompareStrategy strategy = new DefaultCompareStrategy();

    /** 标准答案：4 命题 + 2 关系。 */
    private CompareStrategy.NormalizedContent answer() {
        return new CompareStrategy.NormalizedContent(
                List.of(
                        new CompareStrategy.NormProposition(1, 0, 24, "AS", null),
                        new CompareStrategy.NormProposition(2, 25, 49, "SF", null),
                        new CompareStrategy.NormProposition(3, 50, 74, "SM", "SM-C"),
                        new CompareStrategy.NormProposition(4, 75, 99, "JG", null)),
                List.of(
                        new CompareStrategy.NormRelation(1, "S", "2", "1"),
                        new CompareStrategy.NormRelation(2, "S", "3", "4")));
    }

    @Test
    void 完全一致时得分满分且无差异() {
        CompareResultVO result = strategy.compare(answer(), answer());
        assertThat(result.propItems()).extracting(CompareResultVO.PropCompareItem::conclusion)
                .containsOnly("OK");
        assertThat(result.relItems()).isEmpty();
        assertThat(result.score()).isEqualTo(100.0);
    }

    @Test
    void 漏标命题标记为MI() {
        CompareStrategy.NormalizedContent stu = new CompareStrategy.NormalizedContent(
                List.of(
                        new CompareStrategy.NormProposition(1, 0, 24, "AS", null),
                        new CompareStrategy.NormProposition(2, 25, 49, "SF", null),
                        new CompareStrategy.NormProposition(3, 50, 74, "SM", "SM-C")),
                List.of(
                        new CompareStrategy.NormRelation(1, "S", "2", "1"),
                        new CompareStrategy.NormRelation(2, "S", "3", "4")));
        CompareResultVO result = strategy.compare(stu, answer());
        assertThat(result.propItems()).extracting(CompareResultVO.PropCompareItem::conclusion)
                .contains("MI");
        assertThat(result.missing()).contains("4");
    }

    @Test
    void 多标命题标记为MU() {
        CompareStrategy.NormalizedContent stu = new CompareStrategy.NormalizedContent(
                List.of(
                        new CompareStrategy.NormProposition(1, 0, 24, "AS", null),
                        new CompareStrategy.NormProposition(2, 25, 49, "SF", null),
                        new CompareStrategy.NormProposition(3, 50, 74, "SM", "SM-C"),
                        new CompareStrategy.NormProposition(4, 75, 99, "JG", null),
                        new CompareStrategy.NormProposition(5, 100, 110, "Non-O", null)),
                List.of(
                        new CompareStrategy.NormRelation(1, "S", "2", "1"),
                        new CompareStrategy.NormRelation(2, "S", "3", "4")));
        CompareResultVO result = strategy.compare(stu, answer());
        assertThat(result.propItems()).extracting(CompareResultVO.PropCompareItem::conclusion)
                .contains("MU");
        assertThat(result.extra()).contains("5");
    }

    @Test
    void 范围相同标签不同标记为LD() {
        CompareStrategy.NormalizedContent stu = new CompareStrategy.NormalizedContent(
                List.of(
                        new CompareStrategy.NormProposition(1, 0, 24, "AS", null),
                        new CompareStrategy.NormProposition(2, 25, 49, "SF", null),
                        new CompareStrategy.NormProposition(3, 50, 74, "GM", null), // 标签错：应为 SM/SM-C
                        new CompareStrategy.NormProposition(4, 75, 99, "JG", null)),
                List.of(
                        new CompareStrategy.NormRelation(1, "S", "2", "1"),
                        new CompareStrategy.NormRelation(2, "S", "3", "4")));
        CompareResultVO result = strategy.compare(stu, answer());
        assertThat(result.propItems()).extracting(CompareResultVO.PropCompareItem::conclusion)
                .contains("LD");
    }

    @Test
    void 范围部分重叠标记为RD() {
        CompareStrategy.NormalizedContent stu = new CompareStrategy.NormalizedContent(
                List.of(
                        new CompareStrategy.NormProposition(1, 0, 24, "AS", null),
                        new CompareStrategy.NormProposition(2, 25, 49, "SF", null),
                        new CompareStrategy.NormProposition(3, 50, 70, "SM", "SM-C"), // 范围错：应为 50-74，但标签对
                        new CompareStrategy.NormProposition(4, 75, 99, "JG", null)),
                List.of(
                        new CompareStrategy.NormRelation(1, "S", "2", "1"),
                        new CompareStrategy.NormRelation(2, "S", "3", "4")));
        CompareResultVO result = strategy.compare(stu, answer());
        assertThat(result.propItems()).extracting(CompareResultVO.PropCompareItem::conclusion)
                .contains("RD");
    }

    @Test
    void 范围偏移且标签不同时优先判LD() {
        // 对齐 design-doc 三步判定：配对后先判标签，标签不同判 LD，而不是 RD
        CompareStrategy.NormalizedContent stu = new CompareStrategy.NormalizedContent(
                List.of(
                        new CompareStrategy.NormProposition(1, 0, 24, "AS", null),
                        new CompareStrategy.NormProposition(2, 25, 49, "SF", null),
                        new CompareStrategy.NormProposition(3, 50, 70, "GM", null), // 范围错 + 标签也错：应为 SM/SM-C
                        new CompareStrategy.NormProposition(4, 75, 99, "JG", null)),
                List.of(
                        new CompareStrategy.NormRelation(1, "S", "2", "1"),
                        new CompareStrategy.NormRelation(2, "S", "3", "4")));
        CompareResultVO result = strategy.compare(stu, answer());
        assertThat(result.propItems()).extracting(CompareResultVO.PropCompareItem::conclusion)
                .contains("LD")
                .doesNotContain("RD");
    }

    @Test
    void 关系缺失标记为RM() {
        CompareStrategy.NormalizedContent stu = new CompareStrategy.NormalizedContent(
                List.of(
                        new CompareStrategy.NormProposition(1, 0, 24, "AS", null),
                        new CompareStrategy.NormProposition(2, 25, 49, "SF", null),
                        new CompareStrategy.NormProposition(3, 50, 74, "SM", "SM-C"),
                        new CompareStrategy.NormProposition(4, 75, 99, "JG", null)),
                List.of(
                        new CompareStrategy.NormRelation(1, "S", "2", "1")));
        CompareResultVO result = strategy.compare(stu, answer());
        assertThat(result.relItems()).extracting(CompareResultVO.RelCompareItem::conclusion)
                .contains("RM");
    }

    @Test
    void 关系多余标记为RX() {
        CompareStrategy.NormalizedContent stu = new CompareStrategy.NormalizedContent(
                List.of(
                        new CompareStrategy.NormProposition(1, 0, 24, "AS", null),
                        new CompareStrategy.NormProposition(2, 25, 49, "SF", null),
                        new CompareStrategy.NormProposition(3, 50, 74, "SM", "SM-C"),
                        new CompareStrategy.NormProposition(4, 75, 99, "JG", null)),
                List.of(
                        new CompareStrategy.NormRelation(1, "S", "2", "1"),
                        new CompareStrategy.NormRelation(2, "S", "3", "4"),
                        new CompareStrategy.NormRelation(3, "A", "1", "3"))); // 完全多余：标准答案无 1→3
        CompareResultVO result = strategy.compare(stu, answer());
        assertThat(result.relItems()).extracting(CompareResultVO.RelCompareItem::conclusion)
                .contains("RX");
    }

    @Test
    void 关系类型不同标记为RT() {
        CompareStrategy.NormalizedContent stu = new CompareStrategy.NormalizedContent(
                List.of(
                        new CompareStrategy.NormProposition(1, 0, 24, "AS", null),
                        new CompareStrategy.NormProposition(2, 25, 49, "SF", null),
                        new CompareStrategy.NormProposition(3, 50, 74, "SM", "SM-C"),
                        new CompareStrategy.NormProposition(4, 75, 99, "JG", null)),
                List.of(
                        new CompareStrategy.NormRelation(1, "S", "2", "1"),
                        new CompareStrategy.NormRelation(2, "A", "3", "4"))); // 类型错：应为 S
        CompareResultVO result = strategy.compare(stu, answer());
        assertThat(result.relItems()).extracting(CompareResultVO.RelCompareItem::conclusion)
                .contains("RT");
    }

    @Test
    void 关系方向相反标记为RR() {
        CompareStrategy.NormalizedContent stu = new CompareStrategy.NormalizedContent(
                List.of(
                        new CompareStrategy.NormProposition(1, 0, 24, "AS", null),
                        new CompareStrategy.NormProposition(2, 25, 49, "SF", null),
                        new CompareStrategy.NormProposition(3, 50, 74, "SM", "SM-C"),
                        new CompareStrategy.NormProposition(4, 75, 99, "JG", null)),
                List.of(
                        new CompareStrategy.NormRelation(1, "S", "2", "1"),
                        new CompareStrategy.NormRelation(2, "S", "4", "3"))); // 方向反：应为 3→4
        CompareResultVO result = strategy.compare(stu, answer());
        assertThat(result.relItems()).extracting(CompareResultVO.RelCompareItem::conclusion)
                .contains("RR");
    }
}
