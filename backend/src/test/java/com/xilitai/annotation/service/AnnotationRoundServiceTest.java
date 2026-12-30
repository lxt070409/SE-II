package com.xilitai.annotation.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xilitai.annotation.dto.AnnotationRequests.*;
import com.xilitai.annotation.dto.AnnotationResponses.Label;
import com.xilitai.annotation.mapper.AnnotationRoundMapper;
import com.xilitai.annotation.mapper.AnnotationRoundMapper.Frozen;
import com.xilitai.annotation.mapper.AnnotationSubmissionMapper;
import com.xilitai.annotation.mapper.AnnotationWorkspaceMapper;
import com.xilitai.annotation.mapper.AnnotationWorkspaceMapper.*;
import com.xilitai.common.security.AuthUserContext;
import com.xilitai.common.web.BusinessException;
import com.xilitai.task.vo.AssignmentVO.AnnotationDocument;
import com.xilitai.task.vo.AssignmentVO.Annotator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class AnnotationRoundServiceTest {
    private final AnnotationRoundMapper rounds = mock(AnnotationRoundMapper.class);
    private final AnnotationWorkspaceMapper drafts = mock(AnnotationWorkspaceMapper.class);
    private final AnnotationSubmissionMapper submissions = mock(AnnotationSubmissionMapper.class);
    private final AnnotationWorkspaceService workspace = mock(AnnotationWorkspaceService.class);
    private final AnnotationAccess access = mock(AnnotationAccess.class);
    private final AnnotationData data = new AnnotationData(new ObjectMapper());
    private final AnnotationRoundService service =
            new AnnotationRoundService(rounds, drafts, submissions, workspace, data, access);

    private final AuthUserContext judge = new AuthUserContext(3, List.of("ADJUDICATOR"), "ADJUDICATOR");
    private final AnnotationDocument doc = new AnnotationDocument(1, 7, 13L, "ACTIVE", "g1",
            null, "v1", "序甲。甲。", 1, 5);
    private final List<Annotator> owners = List.of(new Annotator(2, 12, "甲"), new Annotator(6, 16, "乙"));
    private final List<Segment> cuts = List.of(new Segment("u_31", 1, 3), new Segment("u_32", 3, 5));

    private void review(Source source, List<Annotator> assigned) {
        when(workspace.source(judge, null, 7, "ADJUDICATOR", true)).thenReturn(source);
        when(access.annotators(doc)).thenReturn(assigned);
    }

    private void candidate(long user, long assignment, int version) {
        when(drafts.findByDraftOwner(7, user)).thenReturn(new Draft(100 + user, assignment, "g1",
                null, Round.PROPOSITION, "DRAFT", version, data.encode(cuts), null));
    }

    @Test
    void disallowsSelfReviewEvenWithTwoAssignedAnnotators() {
        review(new Source(doc, null, null, null), List.of(owners.get(0), new Annotator(3, 13, "丙")));
        assertThatExceptionOfType(BusinessException.class).isThrownBy(() -> service.candidates(judge, 7))
                .extracting(BusinessException::getCode).isEqualTo(1002);
        verifyNoInteractions(drafts);
    }

    @ParameterizedTest
    @ValueSource(longs = {12, 99})
    void missingOwnerAndReassignedDraftCannotBeCandidates(long firstAssignment) {
        review(new Source(doc, null, null, null), owners);
        // 12 为原分配，此时仅缺第二人的草稿。99 表示首份草稿的分配已失效。
        candidate(2, firstAssignment, 2);
        assertThatExceptionOfType(BusinessException.class).isThrownBy(() -> service.candidates(judge, 7))
                .extracting(BusinessException::getCode).isEqualTo(4002);
        verify(drafts, times(firstAssignment == 12 ? 1 : 0)).findByDraftOwner(7, 6);
    }

    @Test
    void changedAssignmentSetInvalidatesPublicationEvenIfRemainingVersionsMatch() {
        review(new Source(doc, null, null, null), owners);
        candidate(2, 12, 2);
        candidate(6, 16, 4);
        assertThatExceptionOfType(BusinessException.class)
                .isThrownBy(() -> service.publish(judge, 7, Map.of(2L, 2), cuts))
                .extracting(BusinessException::getCode).isEqualTo(4002);
        verifyNoInteractions(rounds, submissions);
    }

    @Test
    void threeOwnersGetOnePublicationWithoutFabricatedPairwisePercentage() {
        review(new Source(doc, null, null, null), List.of(owners.get(0), owners.get(1), new Annotator(8, 18, "丙")));
        candidate(2, 12, 2);
        candidate(6, 16, 4);
        candidate(8, 18, 1);
        var versions = Map.of(2L, 2, 6L, 4, 8L, 1);
        when(rounds.findByPublishedDoc(7)).thenReturn(44L);
        when(drafts.findByPublishedSegments(44, true)).thenReturn(cuts);
        versions.forEach((user, v) -> when(rounds.updateAlignment(100 + user, v, data.encode(cuts), 44, 3))
                .thenReturn(1));

        assertThat(service.publish(judge, 7, versions, cuts)).isEqualTo(44);
        verify(rounds).insertPublication(7, "g1", 3, null);
        versions.forEach((user, v) -> verify(rounds).updateAlignment(100 + user, v, data.encode(cuts), 44, 3));
        verify(submissions).insertAudit(eq(3L), eq("SEGMENT_PUBLISH"), eq("SEGMENT_VERSION"), eq(44L), anyString());
    }

    @Test
    void alignmentConflictDoesNotReportSuccessOrContinueWithOtherOwners() {
        review(new Source(doc, null, null, null), owners);
        candidate(2, 12, 2);
        candidate(6, 16, 4);
        when(rounds.findByPublishedDoc(7)).thenReturn(44L);
        when(drafts.findByPublishedSegments(44, true)).thenReturn(cuts);
        when(rounds.updateAlignment(102, 2, data.encode(cuts), 44, 3)).thenReturn(0);
        assertThatExceptionOfType(BusinessException.class)
                .isThrownBy(() -> service.publish(judge, 7, Map.of(2L, 2, 6L, 4), cuts))
                .extracting(BusinessException::getCode).isEqualTo(4002);
        verify(rounds).insertPublication(7, "g1", 3, new BigDecimal("100.00"));
        verify(rounds, never()).updateAlignment(eq(106L), anyInt(), anyString(), anyLong(), anyLong());
        verifyNoInteractions(submissions);
    }

    private static final Frozen FIRST = new Frozen(71, 31L, 1, 1, 3, "SF", null);

    private void frozenVersion(List<Frozen> rows) {
        var source = new Source(doc, null, 44L, 55L);
        review(source, owners);
        when(drafts.findByPublishedSegments(44, true)).thenReturn(cuts);
        when(workspace.labels(source)).thenReturn(List.of(new Label("SF", "事实", 1, null, "PROPOSITION", 1)));
        when(rounds.findByFrozenVersion(55, "g1")).thenReturn(rows);
    }

    @Test
    void mismatchedFrozenVersionStopsBeforeLoadingAnyPropositions() {
        review(new Source(doc, null, 44L, 55L), owners);
        assertThatExceptionOfType(BusinessException.class).isThrownBy(() -> service.openRelations(judge, 7, 54))
                .extracting(BusinessException::getCode).isEqualTo(4002);
        verifyNoInteractions(drafts, rounds, submissions);
    }

    @Test
    void replacedPublicationCannotAdvanceTheRelationRound() {
        frozenVersion(List.of(FIRST, new Frozen(72, 32L, 2, 3, 5, "SF", null)));
        when(drafts.findByDraftOwner(7, 2)).thenReturn(new Draft(102, 12, "g1", "43",
                Round.PROPOSITION, "SUBMITTED", 4, data.encode(cuts), 90L));
        when(submissions.findByCurrentRound(102, 2, Round.PROPOSITION)).thenReturn(
                new AnnotationSubmissionMapper.Entry(90, 7, Round.PROPOSITION, 3, "SUBMITTED", 2, null));
        assertThatExceptionOfType(BusinessException.class).isThrownBy(() -> service.openRelations(judge, 7, 55))
                .extracting(BusinessException::getCode).isEqualTo(4002);
        verify(submissions).findByCurrentRound(102, 2, Round.PROPOSITION);
        verify(rounds, never()).updateRelationRound(anyLong(), anyInt(), anyString(), anyLong());
        verifyNoMoreInteractions(submissions);
    }

    static Stream<List<Frozen>> malformedVersions() {
        return Stream.of(List.<Frozen>of(), List.of(FIRST),
                List.of(FIRST, new Frozen(72, 31L, 2, 1, 3, "SF", null)), // 重复区间
                List.of(FIRST, new Frozen(72, 31L, 2, 3, 5, "SF", null)), // 错片段
                List.of(FIRST, new Frozen(72, 32L, 3, 3, 5, "SF", null)), // 跳号
                List.of(FIRST, new Frozen(72, 32L, 2, 3, 5, "未知", null)));
    }

    @ParameterizedTest
    @MethodSource("malformedVersions")
    void invalidFrozenVersionIsRejectedBeforeAnyPersonalDraftChanges(List<Frozen> rows) {
        frozenVersion(rows);
        assertThatExceptionOfType(BusinessException.class).isThrownBy(() -> service.openRelations(judge, 7, 55))
                .extracting(BusinessException::getCode).isEqualTo(4002);
        verify(rounds).findByFrozenVersion(55, "g1");
        verify(drafts, never()).findByDraftOwner(anyLong(), anyLong());
        verify(rounds, never()).updateRelationRound(anyLong(), anyInt(), anyString(), anyLong());
        verify(drafts, never()).updateRevokedPropositions(anyLong());
        verifyNoInteractions(submissions);
    }
}
