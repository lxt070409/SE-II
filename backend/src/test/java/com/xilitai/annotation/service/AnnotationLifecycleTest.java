package com.xilitai.annotation.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xilitai.annotation.dto.AnnotationRequests.*;
import com.xilitai.annotation.dto.AnnotationResponses.Label;
import com.xilitai.annotation.mapper.*;
import com.xilitai.annotation.mapper.AnnotationSubmissionMapper.Entry;
import com.xilitai.annotation.mapper.AnnotationWorkspaceMapper.Draft;
import com.xilitai.common.security.AuthUserContext;
import com.xilitai.common.security.SecurityService;
import com.xilitai.common.web.BusinessException;
import com.xilitai.task.service.AssignmentService;
import com.xilitai.task.vo.AssignmentVO.AnnotationDocument;
import com.xilitai.task.vo.AssignmentVO.ReviewAssignment;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 使用真实的 B 域服务和 JSON 序列化，隔离任务分配查询与数据库。 */
class AnnotationLifecycleTest {
    private final AssignmentService assignments = mock(AssignmentService.class);
    private final AnnotationWorkspaceMapper drafts = mock(AnnotationWorkspaceMapper.class);
    private final AnnotationDraftMapper versions = mock(AnnotationDraftMapper.class);
    private final AnnotationSubmissionMapper submissions = mock(AnnotationSubmissionMapper.class);
    private final ObjectMapper json = new ObjectMapper();
    private final AnnotationData data = new AnnotationData(json);
    private final AnnotationAccess access = new AnnotationAccess(new SecurityService(), assignments);
    private final AnnotationWorkspaceService workspace = new AnnotationWorkspaceService(drafts,
            new AnnotationDraftService(versions), access, data, new AnnotationLabelAudit(submissions, data));
    private final AnnotationSubmissionService service =
            new AnnotationSubmissionService(submissions, drafts, workspace, data, access);

    private final AuthUserContext owner = new AuthUserContext(2, List.of("ANNOTATOR"), "ANNOTATOR");
    private final LocalDateTime time = LocalDateTime.of(2026, 12, 22, 10, 30);
    private final List<Segment> cuts = List.of(new Segment("u_31", 1, 3), new Segment("u_32", 3, 5));
    private final List<Proposition> props = List.of(new Proposition("p", "P1", "u_31", "甲。", "SF", null),
            new Proposition("q", "P2", "u_32", "乙。", "SF", null));

    private final AnnotationDocument doc = new AnnotationDocument(1, 7, 12L, "ACTIVE", "g1",
            "{\"codes\":[\"SF\"]}", "v1", "序甲。乙。", 1, 5);

    private void document(boolean writing) {
        // MyBatis 查无记录返回 null，Mockito 对 Long 的默认值 0 会被当成真实版本。
        when(drafts.findByFreeze(7, writing)).thenReturn(null);
        when(drafts.findByFinalPropositions(7, writing)).thenReturn(null);
        when(drafts.findByPublication(7, "g1", writing)).thenReturn(null);
        when(drafts.findByDecision(7, 1, writing)).thenReturn(null);
        when(drafts.findByTaskLabels(1)).thenReturn(List.of(new Label("SF", "事实", 1, null, "PROPOSITION", 1),
                new Label("GF", "规范", 1, null, "PROPOSITION", 2)));
        when(assignments.requireAnnotationDocument(writing ? null : 1L, 7, 2, "ANNOTATOR", writing)).thenReturn(doc);
    }

    private void preparePropositionDraft(String status, int version) {
        document(true);
        when(drafts.findByPublication(7, "g1", true)).thenReturn(44L);
        when(drafts.findByPublishedSegments(44, true)).thenReturn(cuts);
        when(versions.findForUpdate(7, 2)).thenReturn(new AnnotationDraftMapper.DraftState(version, 2, time, status));
        when(drafts.findByDraftOwner(7, 2)).thenReturn(new Draft(21, 12, "g1", "44", Round.PROPOSITION,
                status, version, data.encode(cuts), "SUBMITTED".equals(status) ? 91L : null));
        when(drafts.findByPropositions(21)).thenReturn(props);
    }

    private void currentSubmission(String status) {
        when(submissions.findByCurrentRound(21, 2, Round.PROPOSITION))
                .thenReturn(new Entry(91, 7, Round.PROPOSITION, 3, status, 2, time));
    }

    @Test
    void firstReadUsesConfirmedRangeAndOnlyLabelsInTheTaskSnapshot() {
        document(false);
        var result = workspace.workbench(owner, 1, 7);
        assertThat(result.version()).isZero();
        assertThat(result.segments()).containsExactly(new Segment("s1", 1, 5));
        assertThat(result.labels()).extracting(Label::code).containsExactly("SF");
        assertThat(result.activeSubmissionId()).isNull();
        assertThat(result.relationsEditable()).isFalse();
        verifyNoInteractions(versions, submissions);
    }

    @Test
    void labelRemovalIsAuditedByStableIdWithoutLoggingSourceText() throws Exception {
        preparePropositionDraft("DRAFT", 4);
        when(versions.advanceVersion(7, 2, 3)).thenReturn(1);
        var saved = workspace.savePropositions(owner, 7, new SavePropositions(3, List.of(props.get(1))));
        assertThat(saved.version()).isEqualTo(4);
        var detail = ArgumentCaptor.forClass(String.class);
        verify(submissions).insertAudit(eq(2L), eq("ANNOTATION_LABEL_CHANGE"), eq("ANNOTATION_DRAFT"),
                eq(21L), detail.capture());
        var audit = json.readTree(detail.getValue());
        assertThat(audit.path("changes")).hasSize(1);
        assertThat(audit.at("/changes/0/id").asText()).isEqualTo("p");
        assertThat(audit.at("/changes/0/before/primary").asText()).isEqualTo("SF");
        assertThat(audit.at("/changes/0/after").isNull()).isTrue();
        assertThat(detail.getValue()).doesNotContain("甲", "乙", "text");
    }

    @Test
    void submissionSnapshotsPreSubmitVersionAndAuditsNewVersion() throws Exception {
        preparePropositionDraft("DRAFT", 3);
        currentSubmission("SUBMITTED");
        when(submissions.insertSnapshot(eq(21L), eq(2L), eq(3), anyString())).thenReturn(1);
        when(submissions.updateStatus(21, 2, 3, "DRAFT", "SUBMITTED")).thenReturn(1);
        var saved = service.submit(owner, 7, new Submit(3, Round.PROPOSITION));
        assertThat(saved.version()).isEqualTo(4);
        assertThat(saved.submission().version()).isEqualTo(3);
        var snapshot = ArgumentCaptor.forClass(String.class);
        verify(submissions).insertSnapshot(eq(21L), eq(2L), eq(3), snapshot.capture());
        assertThat(json.readTree(snapshot.getValue()).path("propositions")).isEqualTo(json.valueToTree(props));
        var audit = ArgumentCaptor.forClass(String.class);
        verify(submissions).insertAudit(eq(2L), eq("ANNOTATION_SUBMIT"), eq("ANNOTATION_SUBMISSION"),
                eq(91L), audit.capture());
        assertThat(json.readTree(audit.getValue()).path("draftVersion").asInt()).isEqualTo(4);
    }

    @Test
    void failedSnapshotInsertCannotAdvanceDraftOrEmitSuccessAudit() {
        preparePropositionDraft("DRAFT", 3);
        when(submissions.insertSnapshot(eq(21L), eq(2L), eq(3), anyString())).thenReturn(0);
        assertThatExceptionOfType(BusinessException.class)
                .isThrownBy(() -> service.submit(owner, 7, new Submit(3, Round.PROPOSITION)))
                .extracting(BusinessException::getCode).isEqualTo(4002);
        verify(submissions).insertSnapshot(eq(21L), eq(2L), eq(3), anyString());
        verifyNoMoreInteractions(submissions);
    }

    @Test
    void withdrawalReturnsNewVersionWithoutChangingSnapshotVersion() {
        preparePropositionDraft("SUBMITTED", 4);
        currentSubmission("SUBMITTED");
        when(submissions.updateWithdrawn(21, 2, 91, Round.PROPOSITION)).thenReturn(1);
        when(submissions.updateStatus(21, 2, 4, "SUBMITTED", "DRAFT")).thenReturn(1);
        var saved = service.withdraw(owner, 7, new Withdraw(4, 91L));
        assertThat(saved.version()).isEqualTo(5);
        assertThat(saved.submission().version()).isEqualTo(3);
        assertThat(saved.submission().status()).isEqualTo("WITHDRAWN");
        verify(submissions).insertAudit(eq(2L), eq("ANNOTATION_WITHDRAW"), eq("ANNOTATION_SUBMISSION"),
                eq(91L), anyString());
    }

    @ParameterizedTest
    @ValueSource(strings = {"IN_REVIEW", "ADJUDICATED"})
    void withdrawalStopsBeforeWritingWhenReviewerAlreadyTookOver(String status) {
        preparePropositionDraft("SUBMITTED", 4);
        currentSubmission(status);
        assertThatExceptionOfType(BusinessException.class)
                .isThrownBy(() -> service.withdraw(owner, 7, new Withdraw(4, 91L)))
                .extracting(BusinessException::getCode).isEqualTo(4002);
        verify(submissions).findByCurrentRound(21, 2, Round.PROPOSITION);
        verifyNoMoreInteractions(submissions);
    }

    @Test
    void collectionAndBinaryRowsKeepReferencesAcrossSaveAndReload() {
        document(true);
        when(drafts.findByFinalPropositions(7, true)).thenReturn(55L);
        when(drafts.findByPublication(7, "g1", true)).thenReturn(44L);
        when(drafts.findByPublishedSegments(44, true)).thenReturn(cuts);
        when(versions.advanceVersion(7, 2, 5)).thenReturn(1);
        when(drafts.findByDraftOwner(7, 2)).thenReturn(new Draft(21, 12, "g1", "44",
                Round.RELATION, "DRAFT", 6, data.encode(cuts), null));
        when(drafts.findByPropositions(21)).thenReturn(props);
        var p = new Ref(Kind.PROPOSITION, "p");
        var q = new Ref(Kind.PROPOSITION, "q");
        var items = List.of(new Relation("s", "R1", RelationType.S, p, q, null),
                new Relation("i", "R2", RelationType.I, null, null, List.of(p, q, new Ref(Kind.RELATION, "s"))));
        var saved = workspace.saveRelations(owner, 7, new SaveRelations(5, items));
        assertThat(saved.version()).isEqualTo(6);
        ArgumentCaptor<List<AnnotationWorkspaceMapper.RelationRow>> rows = ArgumentCaptor.captor();
        verify(drafts).insertRelations(eq(21L), rows.capture());
        assertThat(rows.getValue().get(0).membersJson()).isNull();
        assertThat(rows.getValue().get(1).fromId()).isNull();
        assertThat(rows.getValue().get(1).toId()).isNull();

        when(drafts.findByFreeze(7, false)).thenReturn(null);
        when(drafts.findByPublication(7, "g1", false)).thenReturn(44L);
        when(drafts.findByFinalPropositions(7, false)).thenReturn(55L);
        when(assignments.requireAnnotationDocument(null, 7, 2, "ANNOTATOR", false)).thenReturn(doc);
        when(drafts.findByRelations(21)).thenReturn(rows.getValue());
        assertThat(workspace.listRelations(owner, 7).relations()).isEqualTo(items);
    }

    @Test
    void frozenDocumentBlocksWritesBeforeTouchingTheVersion() {
        document(true);
        when(drafts.findByFreeze(7, true)).thenReturn(65L);
        assertThatExceptionOfType(BusinessException.class)
                .isThrownBy(() -> workspace.saveSegments(owner, 7, new SaveSegments(3, cuts)))
                .extracting(BusinessException::getCode).isEqualTo(4002);
        verifyNoInteractions(versions, submissions);
        verify(drafts, never()).insertIfAbsent(any(), anyLong(), anyString());
    }

    @Test
    void pendingQueueExcludesFrozenDocumentsBeforePagination() {
        var judge = new AuthUserContext(3, List.of("ADJUDICATOR"), "ADJUDICATOR");
        var done = new ReviewAssignment(1, 7, "甲", "合同", 2);
        var pending = List.of(new ReviewAssignment(1, 9, "乙", "合同", 2),
                new ReviewAssignment(1, 9, "乙", "合同", 6));
        when(assignments.listReviewAssignments(3, 1L, "合同")).thenReturn(List.of(done, pending.get(0), pending.get(1)));
        when(submissions.findByFrozenDocuments(List.of(7L, 9L))).thenReturn(List.of(7L));
        when(submissions.findByPending(pending, 0L, 1)).thenReturn(List.of(
                new AnnotationSubmissionMapper.Pending(9, Round.RELATION, "44", 1, time)));
        when(submissions.findByPendingCount(pending)).thenReturn(1L);
        var page = service.queue(judge, 1, 1, 1L, " 合同 ");
        assertThat(page.total()).isOne();
        assertThat(page.items()).singleElement().satisfies(row -> {
            assertThat(row.docId()).isEqualTo(9);
            assertThat(row.submittedCount()).isOne();
            assertThat(row.assignedCount()).isEqualTo(2);
        });
    }
}
