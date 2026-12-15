package com.xilitai.adjudication;

import com.xilitai.adjudication.service.ComparisonAligner;
import com.xilitai.adjudication.service.ComparisonAligner.Aligned;
import com.xilitai.adjudication.service.ComparisonAligner.Input;
import com.xilitai.adjudication.service.ComparisonAligner.Item;
import com.xilitai.adjudication.service.SnapshotParser.Prop;
import com.xilitai.adjudication.service.SnapshotParser.Ref;
import com.xilitai.adjudication.service.SnapshotParser.Rel;
import com.xilitai.adjudication.service.SnapshotParser.Segment;
import com.xilitai.adjudication.service.SnapshotParser.Snapshot;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 跨版本条目对齐（UC-13，设计说明书 7.3）纯逻辑测试。
 */
class ComparisonAlignerTest {

    private static Snapshot snapshot(List<Segment> segments, List<Prop> props, List<Rel> rels) {
        return new Snapshot("text", 0, 100, segments, props, rels);
    }

    private static Segment seg(String id, int start, int end) {
        return new Segment(id, start, end);
    }

    private static Prop prop(String id, String code, String segmentId, String text, String label) {
        return new Prop(id, code, segmentId, text, label, null);
    }

    private static Ref pref(String id) {
        return new Ref("PROPOSITION", id);
    }

    private static Rel rel(String id, String code, String type, Ref from, Ref to) {
        return new Rel(id, code, type, from, to, List.of());
    }

    private static Input input(long versionId, Snapshot snapshot) {
        return new Input(versionId, snapshot);
    }

    @Test
    void 标注完全一致时条目无分歧且包含全部版本() {
        Snapshot s = snapshot(List.of(seg("s1", 0, 10)),
                List.of(prop("p1", "P1", "s1", "甲", "SF")), List.of());
        Aligned aligned = ComparisonAligner.align(List.of(input(101, s), input(102, s)));

        assertThat(aligned.propositions()).hasSize(1);
        Item item = aligned.propositions().get(0);
        assertThat(item.itemKey()).isEqualTo("P1");
        assertThat(item.conflict()).isFalse();
        assertThat(item.forms()).hasSize(2);
        assertThat(item.forms()).allMatch(ComparisonAligner.Form::present);
    }

    @Test
    void 同标签区间重合过半归为同一条目并标为分歧() {
        Snapshot v1 = snapshot(List.of(seg("s1", 0, 10)),
                List.of(prop("p1", "P1", "s1", "甲", "SF")), List.of());
        Snapshot v2 = snapshot(List.of(seg("s1", 0, 12)),
                List.of(prop("p1", "P1", "s1", "甲", "SF")), List.of());
        Aligned aligned = ComparisonAligner.align(List.of(input(101, v1), input(102, v2)));

        assertThat(aligned.propositions()).hasSize(1);
        assertThat(aligned.propositions().get(0).conflict()).isTrue();
    }

    @Test
    void 区间一致但文本不同的命题标为分歧() {
        Snapshot v1 = snapshot(List.of(seg("s1", 0, 10)),
                List.of(prop("p1", "P1", "s1", "甲", "SF")), List.of());
        Snapshot v2 = snapshot(List.of(seg("s1", 0, 10)),
                List.of(prop("p1", "P1", "s1", "乙", "SF")), List.of());
        Aligned aligned = ComparisonAligner.align(List.of(input(101, v1), input(102, v2)));

        assertThat(aligned.propositions()).hasSize(1);
        assertThat(aligned.propositions().get(0).conflict()).isTrue();
    }

    @Test
    void 标签不同的命题各自成条且均标为分歧() {
        Snapshot v1 = snapshot(List.of(seg("s1", 0, 10)),
                List.of(prop("p1", "P1", "s1", "甲", "SF")), List.of());
        Snapshot v2 = snapshot(List.of(seg("s1", 0, 10)),
                List.of(prop("p2", "P2", "s1", "甲", "GF")), List.of());
        Aligned aligned = ComparisonAligner.align(List.of(input(101, v1), input(102, v2)));

        assertThat(aligned.propositions()).hasSize(2);
        assertThat(aligned.propositions()).allMatch(Item::conflict);
    }

    @Test
    void 只在部分版本出现的命题标为分歧() {
        Snapshot v1 = snapshot(List.of(seg("s1", 0, 10)),
                List.of(prop("p1", "P1", "s1", "甲", "SF")), List.of());
        Snapshot v2 = snapshot(List.of(seg("s1", 0, 10)), List.of(), List.of());
        Aligned aligned = ComparisonAligner.align(List.of(input(101, v1), input(102, v2)));

        assertThat(aligned.propositions()).hasSize(1);
        assertThat(aligned.propositions().get(0).conflict()).isTrue();
        assertThat(aligned.propositions().get(0).forms())
                .extracting(ComparisonAligner.Form::present).containsExactly(true, false);
    }

    @Test
    void 关系按端点集合配对且类型不一致标为分歧() {
        Snapshot v1 = snapshot(List.of(seg("s1", 0, 10), seg("s2", 10, 20)),
                List.of(prop("p1", "P1", "s1", "甲", "SF"), prop("p2", "P2", "s2", "乙", "SF")),
                List.of(rel("r1", "R1", "S", pref("p1"), pref("p2"))));
        Snapshot v2 = snapshot(List.of(seg("s1", 0, 10), seg("s2", 10, 20)),
                List.of(prop("p1", "P1", "s1", "甲", "SF"), prop("p2", "P2", "s2", "乙", "SF")),
                List.of(rel("r1", "R1", "A", pref("p1"), pref("p2"))));
        Aligned aligned = ComparisonAligner.align(List.of(input(101, v1), input(102, v2)));

        assertThat(aligned.relations()).hasSize(1);
        Item item = aligned.relations().get(0);
        assertThat(item.conflict()).isTrue();
        assertThat(item.forms()).extracting(ComparisonAligner.Form::relationType)
                .containsExactly("S", "A");
    }

    @Test
    void 关系方向相反归为同一条目并标为分歧() {
        Snapshot v1 = snapshot(List.of(seg("s1", 0, 10), seg("s2", 10, 20)),
                List.of(prop("p1", "P1", "s1", "甲", "SF"), prop("p2", "P2", "s2", "乙", "SF")),
                List.of(rel("r1", "R1", "S", pref("p1"), pref("p2"))));
        Snapshot v2 = snapshot(List.of(seg("s1", 0, 10), seg("s2", 10, 20)),
                List.of(prop("p1", "P1", "s1", "甲", "SF"), prop("p2", "P2", "s2", "乙", "SF")),
                List.of(rel("r1", "R1", "S", pref("p2"), pref("p1"))));
        Aligned aligned = ComparisonAligner.align(List.of(input(101, v1), input(102, v2)));

        assertThat(aligned.relations()).hasSize(1);
        assertThat(aligned.relations().get(0).conflict()).isTrue();
    }

    @Test
    void I类关系按成员集合配对() {
        Snapshot v1 = snapshot(List.of(seg("s1", 0, 10), seg("s2", 10, 20)),
                List.of(prop("p1", "P1", "s1", "甲", "SF"), prop("p2", "P2", "s2", "乙", "SF")),
                List.of(new Rel("r1", "R1", "I", null, null,
                        List.of(pref("p1"), pref("p2")))));
        Snapshot v2 = snapshot(List.of(seg("s1", 0, 10), seg("s2", 10, 20)),
                List.of(prop("p1", "P1", "s1", "甲", "SF"), prop("p2", "P2", "s2", "乙", "SF")),
                List.of(new Rel("r1", "R1", "I", null, null,
                        List.of(pref("p2"), pref("p1")))));
        Aligned aligned = ComparisonAligner.align(List.of(input(101, v1), input(102, v2)));

        assertThat(aligned.relations()).hasSize(1);
        assertThat(aligned.relations().get(0).conflict()).isFalse();
    }

    @Test
    void 重复编码的条目键自动加序号() {
        Snapshot v1 = snapshot(List.of(seg("s1", 0, 10), seg("s2", 10, 20)),
                List.of(prop("p1", "P1", "s1", "甲", "SF"), prop("p2", "P1", "s2", "乙", "SF")),
                List.of());
        Snapshot v2 = snapshot(List.of(seg("s1", 0, 10), seg("s2", 10, 20)),
                List.of(prop("p1", "P1", "s1", "甲", "SF"), prop("p2", "P1", "s2", "乙", "SF")),
                List.of());
        Aligned aligned = ComparisonAligner.align(List.of(input(101, v1), input(102, v2)));

        assertThat(aligned.propositions()).extracting(Item::itemKey)
                .containsExactly("P1", "P1#2");
        assertThat(aligned.propositions()).allMatch(i -> !i.conflict());
    }

    @Test
    void 空输入返回空结果() {
        Aligned aligned = ComparisonAligner.align(List.of());
        assertThat(aligned.propositions()).isEmpty();
        assertThat(aligned.relations()).isEmpty();
    }
}
