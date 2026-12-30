package com.xilitai.annotation.service;

import com.xilitai.annotation.dto.AnnotationRequests.*;
import com.xilitai.annotation.dto.AnnotationResponses.*;
import com.xilitai.common.web.BusinessException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.*;

class AnnotationSubmissionValidatorTest {
    private static final List<Label> LABELS = List.of(new Label("SF", "事实", 1, null, "PROPOSITION", 1));
    private static final List<Segment> PUBLISHED = List.of(new Segment("u_1", 1, 4), new Segment("u_2", 4, 6));
    private static final List<Segment> PERSONAL = List.of(new Segment("a", 1, 4), new Segment("b", 4, 6));
    private static final Proposition FIRST = new Proposition("p", "P1", "a", "𠀀。", "SF", null);
    private static final Proposition SECOND = new Proposition("q", "P2", "b", "乙。", "SF", null);
    private static final List<Proposition> PROPS = List.of(FIRST, SECOND);

    private Workbench draft(Round round, List<Proposition> props, List<Relation> relations) {
        return new Workbench(1, 7, 12, "g1", "v1", "44", "序𠀀。乙。", 1, 6, round, 5,
                false, null, round == Round.RELATION, LABELS, PERSONAL, props, relations);
    }

    private Relation edge(String id, RelationType type, String from, String to) {
        return new Relation(id, id, type, new Ref(Kind.PROPOSITION, from), new Ref(Kind.PROPOSITION, to), null);
    }

    private List<Issue> issues(Workbench draft, Long publishedId, List<Segment> cuts) {
        var error = catchThrowableOfType(AnnotationSubmissionInvalid.class,
                () -> AnnotationSubmissionValidator.validate(draft, publishedId, cuts));
        assertThat(error).isNotNull();
        assertThat(error.getCode()).isEqualTo(3004);
        return error.details().issues();
    }

    @Test
    void comparesUtf16RangesRatherThanPersonalIdsAndRejectsStalePublications() {
        var ready = draft(Round.PROPOSITION, PROPS, List.of());
        AnnotationSubmissionValidator.validate(ready, 44L, PUBLISHED);
        assertThat(issues(ready, 45L, PUBLISHED)).extracting(Issue::kind).containsExactly("DOCUMENT");
        for (var cuts : List.of(List.of(PUBLISHED.get(0)),
                List.of(new Segment("u_1", 1, 3), PUBLISHED.get(1)),
                List.of(PUBLISHED.get(0), new Segment("u_2", 5, 6)))) {
            assertThat(issues(ready, 44L, cuts)).extracting(Issue::kind).containsExactly("DOCUMENT");
        }
    }

    @Test
    void reportsBothInvalidReferencesAndTheUnlabelledSegment() {
        var duplicate = new Proposition("d", "P2", "a", "𠀀。", "SF", null);
        var missing = new Proposition("m", "P3", "removed", "乙。", "SF", null);
        var broken = draft(Round.PROPOSITION, List.of(FIRST, duplicate, missing), List.of());
        assertThat(issues(broken, 44L, PUBLISHED)).extracting(Issue::kind, Issue::id)
                .containsExactlyInAnyOrder(tuple("PROPOSITION", "d"), tuple("PROPOSITION", "m"), tuple("SEGMENT", "b"));
    }

    @Test
    void requiresPropositionsAndEnforcesRoundSpecificRelationRules() {
        var empty = draft(Round.PROPOSITION, List.of(), List.of());
        assertThat(issues(empty, 44L, PUBLISHED)).extracting(Issue::kind)
                .containsExactlyInAnyOrder("SEGMENT", "SEGMENT", "DOCUMENT");
        var early = draft(Round.PROPOSITION, PROPS, List.of(edge("s", RelationType.S, "p", "q")));
        var late = draft(Round.RELATION, PROPS, List.of());
        var stale = draft(Round.RELATION, PROPS, List.of(edge("s", RelationType.S, "p", "gone")));
        for (var invalid : List.of(early, late, stale)) {
            assertThat(issues(invalid, 44L, PUBLISHED)).extracting(Issue::kind).containsExactly("RELATION");
        }
    }

    @Test
    void parallelSupportAndAttackAreLegalButAReverseEdgeStillRaises3002() {
        var support = edge("s", RelationType.S, "p", "q");
        var attack = edge("a", RelationType.A, "p", "q");
        var valid = draft(Round.RELATION, PROPS, List.of(support, attack));
        AnnotationSubmissionValidator.validate(valid, 44L, PUBLISHED);
        var cycle = draft(Round.RELATION, PROPS, List.of(support, attack, edge("j", RelationType.J, "q", "p")));
        assertThatExceptionOfType(BusinessException.class)
                .isThrownBy(() -> AnnotationSubmissionValidator.validate(cycle, 44L, PUBLISHED))
                .extracting(BusinessException::getCode).isEqualTo(3002);
    }
}
