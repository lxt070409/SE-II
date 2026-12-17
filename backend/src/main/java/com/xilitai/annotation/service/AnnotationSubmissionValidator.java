package com.xilitai.annotation.service;

import com.xilitai.annotation.dto.AnnotationRequests.*;
import com.xilitai.annotation.dto.AnnotationResponses.*;
import com.xilitai.common.web.BusinessException;
import com.xilitai.common.web.ErrorCode;
import java.util.*;

/** 只校验已持久化的整份草稿，不能相信客户端已完成前置校验。 */
final class AnnotationSubmissionValidator {
    private AnnotationSubmissionValidator() {}

    static void validate(Workbench draft, Long publishedId, List<Segment> published) {
        List<Issue> issues = new ArrayList<>();
        if (publishedId == null || !publishedId.toString().equals(draft.uniformTextVersion())
                || !sameRanges(draft.segments(), published)) {
            issues.add(new Issue("DOCUMENT", null, "请先确认并采用已发布的统一切分版本"));
        }
        validatePropositions(draft, issues);
        validateRelations(draft, issues);
        if (!issues.isEmpty()) throw new AnnotationSubmissionInvalid(issues);
    }

    private static void validatePropositions(Workbench draft, List<Issue> issues) {
        var segments = draft.segments();
        if (!AnnotationDraftValidator.covers(segments, draft.charStart(), draft.charEnd())) {
            issues.add(new Issue("SEGMENT", null, "切分未完整覆盖确认范围"));
        }
        Map<String, Segment> byId = new HashMap<>();
        for (Segment s : segments) byId.put(s.id(), s);
        Set<String> labeled = new HashSet<>();
        for (Proposition item : draft.propositions()) {
            Segment segment = byId.get(item.segmentId());
            if (segment == null || !labeled.add(item.segmentId())) {
                issues.add(new Issue("PROPOSITION", item.id(), "命题引用不存在或重复的片段"));
            } else if (!matchesText(draft, segment, item)) {
                issues.add(new Issue("PROPOSITION", item.id(), "命题文本与原文不一致"));
            }
            String error = AnnotationDraftValidator.labelError(item, draft.labels(), true);
            if (error != null) issues.add(new Issue("PROPOSITION", item.id(), error));
        }
        for (Segment segment : segments) {
            if (!labeled.contains(segment.id())) issues.add(new Issue("SEGMENT", segment.id(), "片段缺少命题标注"));
        }
        if (draft.propositions().isEmpty()) issues.add(new Issue("DOCUMENT", null, "请先完成至少一条命题"));
    }

    private static boolean matchesText(Workbench draft, Segment segment, Proposition item) {
        return segment.charStart() >= draft.charStart() && segment.charEnd() <= draft.charEnd()
                && segment.charEnd() > segment.charStart()
                && item.text().equals(draft.textSnapshot().substring(segment.charStart(), segment.charEnd()));
    }

    private static void validateRelations(Workbench draft, List<Issue> issues) {
        if (draft.round() == Round.RELATION && draft.relations().isEmpty()) {
            issues.add(new Issue("RELATION", null, "关系轮请先建立论证关系"));
        }
        if (draft.round() == Round.PROPOSITION && !draft.relations().isEmpty()) {
            issues.add(new Issue("RELATION", null, "命题轮不能包含关系"));
        }
        if (issues.isEmpty()) {
            try {
                AnnotationDraftValidator.validateRelations(draft.relations(), draft.propositions(), draft.labels());
            } catch (BusinessException ex) {
                if (ex.getErrorCode() == ErrorCode.ANNOTATION_CYCLE) throw ex;
                issues.add(new Issue("RELATION", null, ex.getMessage()));
            }
        }
    }

    // 个人稳定 ID 可以不同，比较统一切分的有序 UTF-16 边界。
    private static boolean sameRanges(List<Segment> left, List<Segment> right) {
        if (left.size() != right.size()) return false;
        for (int i = 0; i < left.size(); i++) {
            if (!left.get(i).charStart().equals(right.get(i).charStart())
                    || !left.get(i).charEnd().equals(right.get(i).charEnd())) return false;
        }
        return true;
    }
}
