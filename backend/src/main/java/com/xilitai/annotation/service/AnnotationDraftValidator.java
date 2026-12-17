package com.xilitai.annotation.service;

import com.xilitai.annotation.dto.AnnotationRequests.*;
import com.xilitai.annotation.dto.AnnotationResponses.Label;
import com.xilitai.common.web.BusinessException;
import com.xilitai.common.web.ErrorCode;
import java.util.*;

public final class AnnotationDraftValidator {
    private AnnotationDraftValidator() {}

    private static final Map<Character, Character> PAIRS = Map.of(
            '“', '”', '「', '」', '『', '』', '（', '）', '(', ')', '《', '》');

    public static void validateRange(String text, Integer start, Integer end) {
        if (text == null || start == null || end == null || start < 0 || start >= end || end > text.length()
                || splitsPair(text, start) || splitsPair(text, end)) {
            throw new BusinessException(ErrorCode.ANNOTATION_RANGE_INVALID);
        }
    }

    private static boolean splitsPair(String text, int pos) {
        return pos > 0 && pos < text.length() && Character.isSurrogatePair(text.charAt(pos - 1), text.charAt(pos));
    }

    /** 发布和提交要求完整覆盖；草稿可以留白，但所有内部起止点都要检查。 */
    public static void validateSegments(List<Segment> segments, String text, int start, int end) {
        validateDraftSegments(segments, text, start, end);
        if (!covers(segments, start, end)) throw new BusinessException(ErrorCode.ANNOTATION_RANGE_INVALID);
    }

    public static boolean covers(List<Segment> segments, int start, int end) {
        int cursor = start;
        for (Segment segment : segments) {
            if (segment.charStart() != cursor) return false;
            cursor = segment.charEnd();
        }
        return cursor == end;
    }

    public static void validateDraftSegments(List<Segment> segments, String text, int start, int end) {
        validateRange(text, start, end);
        checkOrder(segments, true);
        if (segments.isEmpty()) throw new BusinessException(ErrorCode.ANNOTATION_RANGE_INVALID);
        Deque<Character> stack = new ArrayDeque<>();
        int cursor = start;
        for (Segment segment : segments) {
            if (segment.charStart() < start || segment.charEnd() > end) {
                throw new BusinessException(ErrorCode.ANNOTATION_RANGE_INVALID);
            }
            for (int cut : new int[]{segment.charStart(), segment.charEnd()}) {
                if (cut == end) break;
                while (cursor < cut) {
                    char ch = text.charAt(cursor++);
                    if (PAIRS.containsKey(ch)) stack.push(PAIRS.get(ch));
                    else if (!stack.isEmpty() && stack.peek() == ch) stack.pop();
                }
                if (!stack.isEmpty() || splitsPair(text, cut)) {
                    throw new BusinessException(ErrorCode.ANNOTATION_RANGE_INVALID);
                }
            }
        }
    }

    public static void validateSegments(List<Segment> segments) {
        checkOrder(segments, false);
    }

    private static void checkOrder(List<Segment> segments, boolean allowGaps) {
        Set<String> ids = new HashSet<>();
        Integer previousEnd = null;
        for (Segment segment : segments) {
            if (!ids.add(segment.id()) || segment.charEnd() <= segment.charStart()
                    || (previousEnd != null && (segment.charStart() < previousEnd
                    || (!allowGaps && !previousEnd.equals(segment.charStart()))))) {
                throw new BusinessException(ErrorCode.ANNOTATION_RANGE_INVALID);
            }
            previousEnd = segment.charEnd();
        }
    }

    public static void validatePropositions(List<Proposition> propositions) {
        Set<String> ids = new HashSet<>();
        Set<String> segments = new HashSet<>();
        for (Proposition proposition : propositions) {
            if (!ids.add(proposition.id()) || !segments.add(proposition.segmentId())) {
                throw invalid("命题 ID 或片段重复");
            }
        }
    }

    public static void validatePropositions(List<Proposition> items, List<Segment> segments, List<Label> labels) {
        validatePropositions(items);
        Set<String> available = new HashSet<>();
        segments.forEach(s -> available.add(s.id()));
        for (var p : items) {
            if (!available.contains(p.segmentId())) throw invalid("命题引用了不存在的片段");
            String error = labelError(p, labels, false);
            if (error != null) throw invalid(error);
        }
    }

    static String labelError(Proposition p, List<Label> labels, boolean complete) {
        if (p.labelCode() == null) {
            if (p.subLabelCode() != null) return "未选一级标签时不能选择二级标签";
            return complete ? "请标注一级标签" : null;
        }
        if (labels.stream().noneMatch(l -> l.level() == 1 && l.code().equals(p.labelCode()))) {
            return "一级标签不在任务快照中";
        }
        if (complete && "GM".equals(p.labelCode()) && p.subLabelCode() == null) return "GM 必须选择二级标签";
        if (p.subLabelCode() != null && (!Set.of("GM", "SM").contains(p.labelCode())
                || labels.stream().noneMatch(l -> l.level() == 2 && l.code().equals(p.subLabelCode())
                && p.labelCode().equals(l.parentCode())))) return "二级标签与一级标签不匹配";
        return null;
    }

    public static void validateRelations(List<Relation> items, List<Proposition> propositions, List<Label> labels) {
        validateRelations(items);
        Set<String> legal = new HashSet<>();
        for (var p : propositions) {
            if (labels.stream().anyMatch(l -> l.level() == 1 && "PROPOSITION".equals(l.category())
                    && l.code().equals(p.labelCode()))) legal.add(p.id());
        }
        for (var relation : items) {
            for (var ref : endpoints(relation)) {
                if (ref.kind() == Kind.PROPOSITION && !legal.contains(ref.id())) {
                    throw invalid("关系只能引用本草稿中的论证命题");
                }
            }
        }
    }

    private record Edge(RelationType type, Collection<Ref> refs) {}

    /** 所有类型均检查嵌套依赖；仅 S/A/J 参与有向环。M/I 按无序成员判重。 */
    public static void validateRelations(List<Relation> relations) {
        Map<Edge, String> seen = new HashMap<>();
        Map<Ref, Set<Ref>> dependencies = new HashMap<>();
        Map<Ref, Set<Ref>> directed = new HashMap<>();
        for (Relation relation : relations) {
            Ref self = new Ref(Kind.RELATION, relation.id());
            List<Ref> refs = endpoints(relation);
            if (dependencies.putIfAbsent(self, new HashSet<>(refs)) != null) {
                throw invalid("关系 ID 重复");
            }
            boolean symmetric = relation.type() == RelationType.I || relation.type() == RelationType.M;
            if (relation.type() == RelationType.M && relation.fromRef().equals(relation.toRef())) {
                throw new BusinessException(ErrorCode.ANNOTATION_CYCLE);
            }
            var edge = new Edge(relation.type(), symmetric ? Set.copyOf(refs) : refs);
            String previous = seen.putIfAbsent(edge, relation.id());
            if (previous != null) throw invalid("关系与 " + previous + " 重复");
            if (!symmetric) {
                directed.computeIfAbsent(relation.fromRef(), key -> new HashSet<>()).add(relation.toRef());
            }
        }
        for (Set<Ref> refs : dependencies.values()) {
            for (Ref ref : refs) {
                if (ref.kind() == Kind.RELATION && !dependencies.containsKey(ref)) {
                    throw invalid("引用的关系不存在");
                }
            }
        }
        checkAcyclic(dependencies);
        checkAcyclic(directed);
    }

    private static List<Ref> endpoints(Relation relation) {
        if (relation.type() == RelationType.I) {
            var refs = relation.memberRefs();
            if (relation.fromRef() != null || relation.toRef() != null || refs == null
                    || refs.size() < 2 || new HashSet<>(refs).size() != refs.size()) {
                throw invalid("同一关系需要至少两个不同成员");
            }
            return refs;
        }
        if (relation.fromRef() == null || relation.toRef() == null || relation.memberRefs() != null) {
            throw invalid("二元关系仅接受 fromRef 与 toRef");
        }
        return List.of(relation.fromRef(), relation.toRef());
    }

    private static void checkAcyclic(Map<Ref, Set<Ref>> edges) {
        Map<Ref, Integer> indegree = new HashMap<>();
        edges.forEach((source, targets) -> {
            indegree.putIfAbsent(source, 0);
            targets.forEach(target -> indegree.merge(target, 1, Integer::sum));
        });
        Deque<Ref> ready = new ArrayDeque<>();
        indegree.forEach((node, count) -> { if (count == 0) ready.add(node); });
        int visited = 0;
        while (!ready.isEmpty()) {
            visited++;
            for (Ref target : edges.getOrDefault(ready.remove(), Set.of())) {
                if (indegree.merge(target, -1, Integer::sum) == 0) ready.add(target);
            }
        }
        if (visited < indegree.size()) throw new BusinessException(ErrorCode.ANNOTATION_CYCLE);
    }

    private static BusinessException invalid(String message) {
        return new BusinessException(ErrorCode.VALIDATION_ERROR, message);
    }
}
