package com.xilitai.adjudication.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;

/**
 * 标注提交快照（{@code res_annotation_submission.snapshot_json}）解析器。
 *
 * <p>快照结构沿用契约中的标注对象：{@code textSnapshot/charStart/charEnd/segments/propositions/relations}，
 * 字段名与 {@code AnnotationSegment}、{@code AnnotationProposition}、{@code AnnotationRelation} 一致。</p>
 */
public final class SnapshotParser {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private SnapshotParser() {
    }

    /** 片段（对应 AnnotationSegment）。 */
    public record Segment(String id, int charStart, int charEnd) {
    }

    /** 命题（对应 AnnotationProposition）。 */
    public record Prop(String id, String code, String segmentId, String text,
                       String labelCode, String subLabelCode) {
    }

    /** 关系引用（对应 AnnotationRef）。 */
    public record Ref(String kind, String id) {
    }

    /** 关系（对应 AnnotationRelation：有向关系或 I 类成员集合）。 */
    public record Rel(String id, String code, String type,
                      Ref fromRef, Ref toRef, List<Ref> memberRefs) {

        public Rel {
            memberRefs = memberRefs == null ? List.of() : List.copyOf(memberRefs);
        }
    }

    /** 一份提交快照。 */
    public record Snapshot(String textSnapshot, int charStart, int charEnd,
                           List<Segment> segments, List<Prop> props, List<Rel> rels) {

        public Snapshot {
            segments = segments == null ? List.of() : List.copyOf(segments);
            props = props == null ? List.of() : List.copyOf(props);
            rels = rels == null ? List.of() : List.copyOf(rels);
        }
    }

    /**
     * 解析快照 JSON。
     *
     * @throws IllegalStateException 快照不是合法 JSON 对象时
     */
    public static Snapshot parse(String json) {
        if (json == null || json.isBlank()) {
            throw new IllegalStateException("标注快照为空");
        }
        JsonNode root;
        try {
            root = MAPPER.readTree(json);
        } catch (Exception ex) {
            throw new IllegalStateException("标注快照不是合法 JSON", ex);
        }
        if (root == null || !root.isObject()) {
            throw new IllegalStateException("标注快照不是 JSON 对象");
        }

        List<Segment> segments = new ArrayList<>();
        for (JsonNode n : array(root, "segments")) {
            segments.add(new Segment(text(n, "id"), intOf(n, "charStart"), intOf(n, "charEnd")));
        }
        List<Prop> props = new ArrayList<>();
        for (JsonNode n : array(root, "propositions")) {
            props.add(new Prop(text(n, "id"), text(n, "code"), text(n, "segmentId"), text(n, "text"),
                    text(n, "labelCode"), text(n, "subLabelCode")));
        }
        List<Rel> rels = new ArrayList<>();
        for (JsonNode n : array(root, "relations")) {
            List<Ref> members = new ArrayList<>();
            for (JsonNode m : array(n, "memberRefs")) {
                members.add(ref(m));
            }
            rels.add(new Rel(text(n, "id"), text(n, "code"), text(n, "type"),
                    ref(n.get("fromRef")), ref(n.get("toRef")), members));
        }
        return new Snapshot(text(root, "textSnapshot"), intOf(root, "charStart"), intOf(root, "charEnd"),
                segments, props, rels);
    }

    private static Ref ref(JsonNode n) {
        if (n == null || n.isNull() || !n.isObject()) {
            return null;
        }
        return new Ref(text(n, "kind"), text(n, "id"));
    }

    private static Iterable<JsonNode> array(JsonNode parent, String field) {
        JsonNode n = parent.get(field);
        if (n == null || !n.isArray()) {
            return List.of();
        }
        return n;
    }

    private static String text(JsonNode parent, String field) {
        if (parent == null || !parent.has(field)) {
            return null;
        }
        JsonNode n = parent.get(field);
        return n == null || n.isNull() ? null : n.asText();
    }

    private static int intOf(JsonNode parent, String field) {
        if (parent == null || !parent.has(field)) {
            return 0;
        }
        JsonNode n = parent.get(field);
        return n == null || n.isNull() ? 0 : n.asInt();
    }
}
