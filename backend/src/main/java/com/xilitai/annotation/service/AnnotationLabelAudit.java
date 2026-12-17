package com.xilitai.annotation.service;

import com.xilitai.annotation.dto.AnnotationRequests.Proposition;
import com.xilitai.annotation.mapper.AnnotationSubmissionMapper;
import org.springframework.stereotype.Component;
import java.util.*;

/** 一次保存只写一条审计，按稳定 ID 记录标签变化，不复制文书原文。 */
@Component
final class AnnotationLabelAudit {
    private record Labels(String primary, String secondary) {}
    private record Change(String id, Labels before, Labels after) {}

    private final AnnotationSubmissionMapper mapper;
    private final AnnotationData data;

    AnnotationLabelAudit(AnnotationSubmissionMapper mapper, AnnotationData data) {
        this.mapper = mapper;
        this.data = data;
    }

    void record(long actor, long draftId, int version, List<Proposition> before, List<Proposition> after) {
        Map<String, Labels> old = labeled(before);
        Map<String, Labels> next = labeled(after);
        var ids = new LinkedHashSet<>(old.keySet());
        ids.addAll(next.keySet());
        var changes = ids.stream().filter(id -> !Objects.equals(old.get(id), next.get(id)))
                .map(id -> new Change(id, old.get(id), next.get(id))).toList();
        if (!changes.isEmpty()) {
            mapper.insertAudit(actor, "ANNOTATION_LABEL_CHANGE", "ANNOTATION_DRAFT", draftId,
                    data.encode(Map.of("version", version, "changes", changes)));
        }
    }

    private static Map<String, Labels> labeled(List<Proposition> items) {
        var result = new LinkedHashMap<String, Labels>();
        for (var p : items) {
            if (p.labelCode() != null) result.put(p.id(), new Labels(p.labelCode(), p.subLabelCode()));
        }
        return result;
    }
}
