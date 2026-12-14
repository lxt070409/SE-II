package com.xilitai.annotation.service;

import com.xilitai.annotation.dto.AnnotationRequests.*;
import com.xilitai.common.web.BusinessException;
import com.xilitai.common.web.ErrorCode;
import java.util.*;

public final class AnnotationDraftValidator {
    private AnnotationDraftValidator() {}

    /** 原文外边界与引号保护需在 M2 载入任务快照后复核。 */
    public static void validateSegments(List<Segment> segments) {
        Set<String> ids = new HashSet<>();
        Integer previousEnd = null;
        for (Segment segment : segments) {
            if (!ids.add(segment.id()) || segment.charEnd() <= segment.charStart()
                    || (previousEnd != null && !previousEnd.equals(segment.charStart()))) {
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

    /** 分别检查关系引用依赖与有向边；同一集合的成员之间没有方向。 */
    public static void validateRelations(List<Relation> relations) {
        Map<Ref, Set<Ref>> dependencies = new HashMap<>();
        Map<Ref, Set<Ref>> directed = new HashMap<>();
        for (Relation relation : relations) {
            Ref self = new Ref(Kind.RELATION, relation.id());
            List<Ref> refs = endpoints(relation);
            if (dependencies.putIfAbsent(self, new HashSet<>(refs)) != null) {
                throw invalid("关系 ID 重复");
            }
            if (relation.type() != RelationType.I) {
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
            throw invalid("有向关系仅接受 fromRef 与 toRef");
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
