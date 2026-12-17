package com.xilitai.annotation;

import com.xilitai.annotation.dto.AnnotationRequests.*;
import com.xilitai.annotation.service.AnnotationDraftValidator;
import com.xilitai.annotation.service.AnnotationRoundService;
import com.xilitai.common.web.BusinessException;
import org.junit.jupiter.api.Test;
import java.util.List;

import static org.assertj.core.api.Assertions.*;

class AnnotationPolicyTest {
    private final Ref a = new Ref(Kind.PROPOSITION, "a");
    private final Ref b = new Ref(Kind.PROPOSITION, "b");
    private final Relation match = new Relation("m", "M1", RelationType.M, a, b, null);

    @Test
    void matchIsUndirectedButItsDependenciesAreStillChecked() {
        AnnotationDraftValidator.validateRelations(List.of(match, new Relation("s", "S1", RelationType.S, b, a, null)));
        var cycle = List.of(new Relation("m", "M1", RelationType.M, new Ref(Kind.RELATION, "s"), a, null),
                new Relation("s", "S1", RelationType.S, new Ref(Kind.RELATION, "m"), b, null));
        assertThatThrownBy(() -> AnnotationDraftValidator.validateRelations(cycle))
                .isInstanceOf(BusinessException.class).extracting("code").isEqualTo(3002);
    }

    @Test
    void rejectsDuplicatesEvenWhenSymmetricEndpointsAreReordered() {
        var reversed = new Relation("other", "M2", RelationType.M, b, a, null);
        var identity = new Relation("i", "I1", RelationType.I, null, null, List.of(a, b));
        var reordered = new Relation("other", "I2", RelationType.I, null, null, List.of(b, a));
        var support = new Relation("s", "S1", RelationType.S, a, b, null);
        var copy = new Relation("other", "S2", RelationType.S, a, b, null);
        for (var pair : List.of(List.of(match, reversed), List.of(identity, reordered), List.of(support, copy))) {
            assertThatThrownBy(() -> AnnotationDraftValidator.validateRelations(pair))
                    .isInstanceOf(BusinessException.class).hasMessageContaining(pair.get(0).id())
                    .extracting("code").isEqualTo(9002);
        }
    }

    @Test
    void gapsCanBeSavedButNeitherBoundaryCanSplitQuotesOrSurrogates() {
        String text = "甲「乙」😀丙";
        var valid = List.of(new Segment("s1", 0, 1), new Segment("s2", 6, 7));
        AnnotationDraftValidator.validateDraftSegments(valid, text, 0, text.length());
        assertThatThrownBy(() -> AnnotationDraftValidator.validateSegments(valid, text, 0, text.length()))
                .isInstanceOf(BusinessException.class).extracting("code").isEqualTo(3003);
        for (int start : List.of(2, 3, 5)) {
            var invalid = List.of(new Segment("x", start, 7));
            assertThatThrownBy(() -> AnnotationDraftValidator.validateDraftSegments(invalid, text, 0, text.length()))
                    .isInstanceOf(BusinessException.class).extracting("code").isEqualTo(3003);
        }
    }

    @Test
    void agreementUsesBoundariesAndLargerDenominatorOnly() {
        var first = List.of(new Segment("a", 0, 2), new Segment("b", 2, 4), new Segment("c", 4, 6));
        var second = List.of(new Segment("x", 0, 2), new Segment("y", 2, 6));
        assertThat(AnnotationRoundService.agreement(first, second)).isEqualByComparingTo("33.33");
        assertThat(AnnotationRoundService.agreement(second, first)).isEqualByComparingTo("33.33");
    }
}
