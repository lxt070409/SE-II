package com.xilitai.annotation;

import com.xilitai.annotation.dto.AnnotationRequests.*;
import com.xilitai.annotation.dto.AnnotationResponses.Label;
import com.xilitai.annotation.service.AnnotationDraftValidator;
import com.xilitai.common.web.BusinessException;
import org.junit.jupiter.api.Test;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

class AnnotationBoundaryTest {
    private final List<Label> labels = List.of(
            new Label("GM", "形式理由", 1, null, "PROPOSITION", 1),
            new Label("GM-L", "法律条文", 2, "GM", "PROPOSITION", 2),
            new Label("IS", "争议焦点", 1, null, "NON_PROPOSITION", 3));

    @Test
    void cutsIgnorePrefixAndProtectNestedPairsAndSurrogates() {
        String text = "“甲「乙（丙）」😀丁";
        for (int i = 2; i < text.length(); i++) {
            var parts = List.of(new Segment("a", 1, i), new Segment("b", i, text.length()));
            Runnable check = () -> AnnotationDraftValidator.validateSegments(parts, text, 1, text.length());
            if (i == 2 || i == 8 || i == 10) check.run();
            else rejects(3003, check);
        }
        rejects(3003, () -> AnnotationDraftValidator.validateRange(text, 9, text.length()));
        rejects(3003, () -> AnnotationDraftValidator.validateRange(text, 1, 9));
    }

    @Test
    void exactCoverageRequiredForTheConfirmedRange() {
        for (var parts : List.of(List.<Segment>of(), List.of(new Segment("a", 0, 3)),
                List.of(new Segment("a", 1, 2)), List.of(new Segment("a", 1, 4)))) {
            rejects(3003, () -> AnnotationDraftValidator.validateSegments(parts, "前甲乙", 1, 3));
        }
    }

    @Test
    void labelHierarchyAndSegmentMembershipComeFromTask() {
        var segments = List.of(new Segment("a", 0, 1));
        var valid = new Proposition("p", "P1", "a", "甲", "GM", "GM-L");
        AnnotationDraftValidator.validatePropositions(List.of(valid), segments, labels);
        for (var p : List.of(new Proposition("p", "P1", "a", "甲", "IS", "GM-L"),
                new Proposition("p", "P1", "a", "甲", null, "GM-L"),
                new Proposition("p", "P1", "a", "甲", "SF", null),
                new Proposition("p", "P1", "b", "甲", "GM", null))) {
            rejects(9002, () -> AnnotationDraftValidator.validatePropositions(List.of(p), segments, labels));
        }
    }

    @Test
    void identityCannotReferenceMissingOrNonArgumentElements() {
        var props = List.of(new Proposition("p", "P1", "a", "甲", "GM", "GM-L"),
                new Proposition("q", "P2", "b", "乙", "IS", null));
        for (String id : List.of("q", "missing")) {
            var identity = new Relation("i", "R1", RelationType.I, null, null,
                    List.of(new Ref(Kind.PROPOSITION, "p"), new Ref(Kind.PROPOSITION, id)));
            rejects(9002, () -> AnnotationDraftValidator.validateRelations(List.of(identity), props, labels));
        }
    }

    private void rejects(int code, Runnable check) {
        assertThatExceptionOfType(BusinessException.class).isThrownBy(check::run)
                .extracting(BusinessException::getCode).isEqualTo(code);
    }
}
