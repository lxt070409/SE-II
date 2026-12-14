package com.xilitai.annotation;

import com.xilitai.annotation.dto.AnnotationRequests.*;
import com.xilitai.annotation.service.AnnotationDraftValidator;
import com.xilitai.common.web.BusinessException;
import org.junit.jupiter.api.Test;
import java.util.List;

import static org.assertj.core.api.Assertions.*;

class AnnotationDraftValidatorTest {
    private final Ref p1 = new Ref(Kind.PROPOSITION, "p1");
    private final Ref p2 = new Ref(Kind.PROPOSITION, "p2");
    private final Ref r1 = new Ref(Kind.RELATION, "r1");

    private Relation directed(String id, Ref from, Ref to) {
        return new Relation(id, id, RelationType.S, from, to, null);
    }

    @Test
    void nestedRelationAndIdentityMembersCanReferToEarlierOrLaterItems() {
        var identity = new Relation("r2", "R2", RelationType.I, null, null, List.of(r1, p2));
        AnnotationDraftValidator.validateRelations(List.of(identity, directed("r1", p1, p2)));
    }

    @Test
    void rejectsDirectedAndNestedCycles() {
        assertCycle(List.of(directed("r1", p1, p1)));
        assertCycle(List.of(directed("r1", p1, p2), directed("r2", p2, p1)));
        assertCycle(List.of(directed("r1", p1, new Ref(Kind.RELATION, "r2")),
                new Relation("r2", "R2", RelationType.I, null, null, List.of(r1, p2))));
    }

    private void assertCycle(List<Relation> relations) {
        assertThatExceptionOfType(BusinessException.class)
                .isThrownBy(() -> AnnotationDraftValidator.validateRelations(relations))
                .extracting(BusinessException::getCode).isEqualTo(3002);
    }

    @Test
    void unknownRelationAndRepeatedMemberAreInvalid() {
        var duplicated = new Relation("r2", "R2", RelationType.I, null, null, List.of(p1, p1));
        for (Relation invalid : List.of(duplicated, directed("r2", r1, p1))) {
            assertThatExceptionOfType(BusinessException.class)
                    .isThrownBy(() -> AnnotationDraftValidator.validateRelations(List.of(invalid)))
                    .extracting(BusinessException::getCode).isEqualTo(9002);
        }
    }

    @Test
    void draftPropositionLabelsMayBeEmptyButTheSegmentMustBeUnique() {
        var first = new Proposition("p1", "P1", "s1", "事实", null, null);
        var second = new Proposition("p2", "P2", "s1", "事实", null, null);
        AnnotationDraftValidator.validatePropositions(List.of(first));
        assertThatExceptionOfType(BusinessException.class)
                .isThrownBy(() -> AnnotationDraftValidator.validatePropositions(List.of(first, second)))
                .extracting(BusinessException::getCode).isEqualTo(9002);
    }

    @Test
    void adjacentSegmentsUseAbsoluteHalfOpenOffsets() {
        var first = new Segment("s1", 5, 8);
        AnnotationDraftValidator.validateSegments(List.of(first, new Segment("s2", 8, 13)));
        for (int badStart : List.of(7, 9)) {
            assertThatExceptionOfType(BusinessException.class)
                    .isThrownBy(() -> AnnotationDraftValidator.validateSegments(
                            List.of(first, new Segment("s2", badStart, 13))))
                    .extracting(BusinessException::getCode).isEqualTo(3003);
        }
    }
}
