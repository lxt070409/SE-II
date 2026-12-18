package com.xilitai.adjudication;

import com.xilitai.adjudication.mapper.AdjudicationMapper;
import com.xilitai.adjudication.mapper.AdjudicationMapper.DecisionRow;
import com.xilitai.adjudication.mapper.AdjudicationMapper.PublishedSegment;
import com.xilitai.adjudication.mapper.AdjudicationMapper.SubmissionRow;
import com.xilitai.adjudication.service.ComparisonAligner;
import com.xilitai.adjudication.service.ComparisonService;
import com.xilitai.adjudication.service.ComparisonService.AlignedRound;
import com.xilitai.adjudication.service.ComparisonService.ResolvedProposition;
import com.xilitai.adjudication.service.FreezeService;
import com.xilitai.adjudication.vo.FreezeVO;
import com.xilitai.adjudication.vo.IntervalCheckVO;
import com.xilitai.adjudication.vo.IntervalIssueVO;
import com.xilitai.adjudication.vo.PropositionFreezeVO;
import com.xilitai.annotation.service.AnnotationRoundService;
import com.xilitai.common.security.AuthUserContext;
import com.xilitai.common.security.SecurityService;
import com.xilitai.common.web.BusinessException;
import com.xilitai.task.mapper.TaskMapper;
import com.xilitai.task.model.Task;
import com.xilitai.task.service.AssignmentService;
import com.xilitai.task.service.TaskService;
import com.xilitai.task.vo.AssignmentVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 首轮命题定稿与最终定稿冻结（UC-16，设计说明书 7.6）行为测试。
 */
@ExtendWith(MockitoExtension.class)
class FreezeServiceTest {

    private static final AuthUserContext ADJUDICATOR =
            new AuthUserContext(9L, List.of("ADJUDICATOR"), "ADJUDICATOR");
    private static final long DOC_ID = 1L;
    private static final String LABEL_SNAPSHOT = """
            {"guideVersion":"GUIDE-2026.1","codes":["SF","GF","SM","SM-C","GM","GM-L","GM-I","GM-U","GM-M","GM-O","IS","AS","SS","JG","JD","Non-O"]}""";

    @Mock
    private AdjudicationMapper adjudicationMapper;
    @Mock
    private AssignmentService assignmentService;
    @Mock
    private SecurityService securityService;
    @Mock
    private ComparisonService comparisonService;
    @Mock
    private AnnotationRoundService annotationRoundService;
    @Mock
    private TaskMapper taskMapper;
    @Mock
    private TaskService taskService;

    private FreezeService service;

    @BeforeEach
    void setUp() {
        service = new FreezeService(adjudicationMapper, assignmentService, securityService,
                comparisonService, annotationRoundService, taskMapper, taskService);
    }

    private static AssignmentVO.AnnotationDocument document() {
        return new AssignmentVO.AnnotationDocument(10L, DOC_ID, 5L, "ACTIVE", "GUIDE-2026.1",
                LABEL_SNAPSHOT, "V1", "甲乙丙丁", 0, 4);
    }

    private static SubmissionRow submission(long submissionId, String roundType) {
        return new SubmissionRow(submissionId, 10L, DOC_ID, 2L, "甲", roundType, 1, "{}",
                LocalDateTime.of(2026, 12, 15, 10, 0));
    }

    private static ComparisonAligner.Form propForm(long versionId, String text, String label, int start, int end) {
        return new ComparisonAligner.Form(versionId, true, text, label, null, null, null, start, end);
    }

    private static ComparisonAligner.Form relForm(long versionId, String type, String subject, String object) {
        return new ComparisonAligner.Form(versionId, true, null, null, type, subject, object, null, null);
    }

    private static ComparisonAligner.Form relFormI(long versionId, String... memberKeys) {
        return new ComparisonAligner.Form(versionId, true, null, null, "I", null, null, null, null,
                List.of(memberKeys));
    }

    private static ComparisonAligner.Item item(String key, String itemType, boolean conflict,
                                               ComparisonAligner.Form... forms) {
        return new ComparisonAligner.Item(key, itemType, conflict, List.of(forms));
    }

    private void stubDocument() {
        when(assignmentService.requireAnnotationDocument(isNull(), eq(DOC_ID), eq(9L), eq("ADJUDICATOR"), eq(true)))
                .thenReturn(document());
        lenient().when(adjudicationMapper.countFreeze(DOC_ID)).thenReturn(0);
        lenient().when(adjudicationMapper.findFinalVersionId(DOC_ID, 1)).thenReturn(null);
        lenient().when(adjudicationMapper.findFinalVersionId(DOC_ID, 2)).thenReturn(null);
        lenient().when(assignmentService.listAnnotatorsForShare(eq(10L), eq(DOC_ID)))
                .thenReturn(List.of(new AssignmentVO.Annotator(2L, 7L, "甲")));
    }

    private static Map<String, Object> generatedKey(long id) {
        return new HashMap<>();
    }

    private void stubInsertPropSetVersion(long versionId) {
        lenient().doAnswer(invocation -> {
            Map<String, Object> param = invocation.getArgument(0);
            param.put("propSetVersionId", versionId);
            return 1;
        }).when(adjudicationMapper).insertPropSetVersion(anyMap());
    }

    // ------------------------------------------------------------------ 首轮命题定稿

    @Test
    void 首轮定稿写出命题集并开启关系轮() {
        stubDocument();
        List<SubmissionRow> submissions = List.of(submission(101, "PROPOSITION"), submission(102, "PROPOSITION"));
        when(adjudicationMapper.listSubmissions(DOC_ID)).thenReturn(submissions);
        List<ComparisonAligner.Item> propositions = List.of(
                item("P1", "PROPOSITION", false, propForm(101, "甲乙", "SF", 0, 10)),
                item("P2", "PROPOSITION", false, propForm(101, "丙丁", "GF", 10, 20)));
        AlignedRound round = new AlignedRound(1, submissions, List.of(),
                new ComparisonAligner.Aligned(propositions, List.of()));
        when(comparisonService.buildRound(1, submissions)).thenReturn(round);
        when(adjudicationMapper.listDecisions(DOC_ID, 1, "PROPOSITION")).thenReturn(List.of());
        when(comparisonService.intervalCheck(DOC_ID, propositions)).thenReturn(new IntervalCheckVO(true, 2, 2, List.of()));
        List<ResolvedProposition> finals = List.of(
                new ResolvedProposition("P1", 0, 10, "甲乙", "SF"),
                new ResolvedProposition("P2", 10, 20, "丙丁", "GF"));
        when(comparisonService.resolvePropositions(eq(propositions), any())).thenReturn(finals);
        when(adjudicationMapper.listPublishedSegments(DOC_ID)).thenReturn(List.of(
                new PublishedSegment(5L, 1, 0, 10), new PublishedSegment(6L, 2, 10, 20)));
        stubInsertPropSetVersion(301L);

        PropositionFreezeVO result = service.freezePropositions(ADJUDICATOR, DOC_ID);

        assertThat(result.docId()).isEqualTo(DOC_ID);
        assertThat(result.propSetVersionId()).isEqualTo(301L);
        assertThat(result.propositionCount()).isEqualTo(2);
        verify(adjudicationMapper).insertFinalProposition(eq(301L), eq(5L), eq(1), eq(0), eq(10),
                eq("SF"), isNull(), any(), isNull());
        verify(adjudicationMapper).insertFinalProposition(eq(301L), eq(6L), eq(2), eq(10), eq(20),
                eq("GF"), isNull(), any(), isNull());
        verify(annotationRoundService).openRelations(ADJUDICATOR, DOC_ID, 301L);
        verify(adjudicationMapper).insertAudit(eq(9L), eq("PROPOSITION_FREEZE"), eq("PROP_SET_VERSION"),
                eq("301"), any());
    }

    @Test
    void 首轮定稿时仍有分歧被拒() {
        stubDocument();
        List<SubmissionRow> submissions = List.of(submission(101, "PROPOSITION"), submission(102, "PROPOSITION"));
        when(adjudicationMapper.listSubmissions(DOC_ID)).thenReturn(submissions);
        List<ComparisonAligner.Item> propositions = List.of(
                item("P1", "PROPOSITION", true,
                        propForm(101, "甲乙", "SF", 0, 10), propForm(102, "甲乙", "GF", 0, 10)));
        AlignedRound round = new AlignedRound(1, submissions, List.of(),
                new ComparisonAligner.Aligned(propositions, List.of()));
        when(comparisonService.buildRound(1, submissions)).thenReturn(round);
        when(adjudicationMapper.listDecisions(DOC_ID, 1, "PROPOSITION")).thenReturn(List.of());

        BusinessException ex = catchThrowableOfType(BusinessException.class,
                () -> service.freezePropositions(ADJUDICATOR, DOC_ID));

        assertThat(ex.getCode()).isEqualTo(4002);
        assertThat(ex.getMessage()).contains("未裁定");
        verify(comparisonService, org.mockito.Mockito.never()).intervalCheck(anyLong(), any());
    }

    @Test
    void 区间不完整时拒绝首轮定稿并指出问题项() {
        stubDocument();
        List<SubmissionRow> submissions = List.of(submission(101, "PROPOSITION"), submission(102, "PROPOSITION"));
        when(adjudicationMapper.listSubmissions(DOC_ID)).thenReturn(submissions);
        List<ComparisonAligner.Item> propositions = List.of(
                item("P1", "PROPOSITION", false, propForm(101, "甲乙", "SF", 0, 10)));
        AlignedRound round = new AlignedRound(1, submissions, List.of(),
                new ComparisonAligner.Aligned(propositions, List.of()));
        when(comparisonService.buildRound(1, submissions)).thenReturn(round);
        when(adjudicationMapper.listDecisions(DOC_ID, 1, "PROPOSITION")).thenReturn(List.of());
        when(comparisonService.intervalCheck(DOC_ID, propositions)).thenReturn(
                new IntervalCheckVO(false, 2, 1, List.of(new IntervalIssueVO(10, 20, "MISSING"))));

        BusinessException ex = catchThrowableOfType(BusinessException.class,
                () -> service.freezePropositions(ADJUDICATOR, DOC_ID));

        assertThat(ex.getCode()).isEqualTo(4002);
        assertThat(ex.getMessage()).contains("统一切分");
        verify(adjudicationMapper, org.mockito.Mockito.never()).insertPropSetVersion(anyMap());
    }

    @Test
    void 重复首轮定稿被拒() {
        stubDocument();
        when(adjudicationMapper.findFinalVersionId(DOC_ID, 1)).thenReturn(301L);

        BusinessException ex = catchThrowableOfType(BusinessException.class,
                () -> service.freezePropositions(ADJUDICATOR, DOC_ID));

        assertThat(ex.getCode()).isEqualTo(4002);
        assertThat(ex.getMessage()).contains("已定稿");
        verify(adjudicationMapper, org.mockito.Mockito.never()).insertPropSetVersion(anyMap());
    }

    @Test
    void 已冻结的文书不能再定稿() {
        stubDocument();
        when(adjudicationMapper.countFreeze(DOC_ID)).thenReturn(1);

        BusinessException ex = catchThrowableOfType(BusinessException.class,
                () -> service.freezePropositions(ADJUDICATOR, DOC_ID));

        assertThat(ex.getCode()).isEqualTo(4002);
        assertThat(ex.getMessage()).contains("已定稿冻结");
    }

    // ------------------------------------------------------------------ 最终冻结

    private void stubFinalFreeze() {
        stubFinalFreezeRelations(List.of(item("R1", "RELATION", false, relForm(201, "S", "P1", "P2"))));
    }

    private void stubFinalFreezeRelations(List<ComparisonAligner.Item> relations) {
        stubDocument();
        when(adjudicationMapper.findFinalVersionId(DOC_ID, 1)).thenReturn(301L);
        List<SubmissionRow> submissions = List.of(
                submission(101, "PROPOSITION"), submission(102, "PROPOSITION"),
                submission(201, "RELATION"), submission(202, "RELATION"));
        when(adjudicationMapper.listSubmissions(DOC_ID)).thenReturn(submissions);
        List<ComparisonAligner.Item> relProps = List.of(
                item("P1", "PROPOSITION", false, propForm(201, "甲乙", "SF", 0, 10)),
                item("P2", "PROPOSITION", false, propForm(201, "丙丁", "GF", 10, 20)));
        AlignedRound relRound = new AlignedRound(2, submissions, List.of(),
                new ComparisonAligner.Aligned(relProps, relations));
        when(comparisonService.buildRound(2, submissions)).thenReturn(relRound);
        lenient().when(adjudicationMapper.listDecisions(DOC_ID, 2, "RELATION")).thenReturn(List.of());

        List<ComparisonAligner.Item> round1Items = List.of(
                item("P1", "PROPOSITION", false, propForm(101, "甲乙", "SF", 0, 10)),
                item("P2", "PROPOSITION", false, propForm(101, "丙丁", "GF", 10, 20)));
        AlignedRound round1 = new AlignedRound(1, submissions, List.of(),
                new ComparisonAligner.Aligned(round1Items, List.of()));
        lenient().when(comparisonService.buildRound(1, submissions)).thenReturn(round1);
        lenient().when(adjudicationMapper.listDecisions(DOC_ID, 1, "PROPOSITION")).thenReturn(List.of());
        lenient().when(comparisonService.resolvePropositions(eq(round1Items), any())).thenReturn(List.of(
                new ResolvedProposition("P1", 0, 10, "甲乙", "SF"),
                new ResolvedProposition("P2", 10, 20, "丙丁", "GF")));
        stubInsertPropSetVersion(302L);
        lenient().doAnswer(invocation -> {
            Map<String, Object> param = invocation.getArgument(0);
            param.put("freezeId", 77L);
            return 1;
        }).when(adjudicationMapper).insertFreezeSnapshot(anyMap());
        Task task = new Task();
        task.setTaskId(10L);
        task.setStatus("ACTIVE");
        lenient().when(taskMapper.findById(10L)).thenReturn(task);
        lenient().when(taskService.syncFrozenStatusByDocument(DOC_ID)).thenAnswer(invocation -> {
            task.setStatus("FROZEN");
            return true;
        });
    }

    @Test
    void 最终冻结写关系集与快照并返回统计() {
        stubFinalFreeze();

        FreezeVO vo = service.freeze(ADJUDICATOR, DOC_ID, null);

        assertThat(vo.freezeId()).isEqualTo(77L);
        assertThat(vo.docId()).isEqualTo(DOC_ID);
        assertThat(vo.round()).isEqualTo(2);
        assertThat(vo.propositionCount()).isEqualTo(2);
        assertThat(vo.relationCount()).isEqualTo(1);
        assertThat(vo.snapshotHash()).hasSize(64);
        assertThat(vo.taskStatus()).isEqualTo("FROZEN");
        verify(taskService).syncFrozenStatusByDocument(DOC_ID);
        verify(adjudicationMapper).insertFinalRelation(eq(302L), eq("S"), eq("1"), eq("2"),
                eq("S(1,2)"), eq(false), eq(true));

        ArgumentCaptor<Map<String, Object>> freeze = ArgumentCaptor.forClass(Map.class);
        verify(adjudicationMapper).insertFreezeSnapshot(freeze.capture());
        assertThat(freeze.getValue().get("propVersionRef")).isEqualTo("1:301,2:302");
        assertThat(freeze.getValue().get("guideVersion")).isEqualTo("GUIDE-2026.1");
        assertThat((String) freeze.getValue().get("payload")).contains("schemaVersion");
        assertThat(freeze.getValue().get("payloadHash")).isEqualTo(vo.snapshotHash());
        verify(adjudicationMapper).insertAudit(eq(9L), eq("ADJUDICATION_FREEZE"), eq("FREEZE_SNAPSHOT"),
                eq("77"), any());
    }

    @Test
    void 命题轮尚未定稿时不能最终冻结() {
        stubDocument();

        BusinessException ex = catchThrowableOfType(BusinessException.class,
                () -> service.freeze(ADJUDICATOR, DOC_ID, null));

        assertThat(ex.getCode()).isEqualTo(4002);
        assertThat(ex.getMessage()).contains("命题轮尚未定稿");
    }

    @Test
    void 关系轮仍有分歧时不能最终冻结() {
        stubDocument();
        when(adjudicationMapper.findFinalVersionId(DOC_ID, 1)).thenReturn(301L);
        List<SubmissionRow> submissions = List.of(
                submission(201, "RELATION"), submission(202, "RELATION"));
        when(adjudicationMapper.listSubmissions(DOC_ID)).thenReturn(submissions);
        List<ComparisonAligner.Item> relations = List.of(
                item("R1", "RELATION", true,
                        relForm(201, "S", "P1", "P2"), relForm(202, "A", "P1", "P2")));
        when(comparisonService.buildRound(2, submissions)).thenReturn(new AlignedRound(2, submissions,
                List.of(), new ComparisonAligner.Aligned(List.of(), relations)));
        when(adjudicationMapper.listDecisions(DOC_ID, 2, "RELATION")).thenReturn(List.of());

        BusinessException ex = catchThrowableOfType(BusinessException.class,
                () -> service.freeze(ADJUDICATOR, DOC_ID, null));

        assertThat(ex.getCode()).isEqualTo(4002);
        assertThat(ex.getMessage()).contains("未裁定");
        verify(adjudicationMapper, org.mockito.Mockito.never()).insertFreezeSnapshot(anyMap());
    }

    @Test
    void 重复冻结被拒() {
        stubDocument();
        when(adjudicationMapper.countFreeze(DOC_ID)).thenReturn(1);

        BusinessException ex = catchThrowableOfType(BusinessException.class,
                () -> service.freeze(ADJUDICATOR, DOC_ID, null));

        assertThat(ex.getCode()).isEqualTo(4002);
        assertThat(ex.getMessage()).contains("已定稿冻结");
    }

    @Test
    void 关系轮有分配标注员未提交时拒绝冻结并列出名单() {
        stubFinalFreeze();
        when(assignmentService.listAnnotatorsForShare(eq(10L), eq(DOC_ID))).thenReturn(List.of(
                new AssignmentVO.Annotator(2L, 7L, "甲"),
                new AssignmentVO.Annotator(7L, 8L, "丙")));

        BusinessException ex = catchThrowableOfType(BusinessException.class,
                () -> service.freeze(ADJUDICATOR, DOC_ID, null));

        assertThat(ex.getCode()).isEqualTo(4002);
        assertThat(ex.getMessage()).contains("关系轮尚有标注员未提交").contains("丙(7)");
        verify(adjudicationMapper, org.mockito.Mockito.never()).insertFreezeSnapshot(anyMap());
    }

    @Test
    void I关系冻结按成员键生成同一关系表达式() {
        stubFinalFreezeRelations(List.of(item("R1", "RELATION", false,
                relFormI(201, "P1", "P2"))));

        FreezeVO vo = service.freeze(ADJUDICATOR, DOC_ID, null);

        assertThat(vo.relationCount()).isEqualTo(1);
        verify(adjudicationMapper).insertFinalRelation(eq(302L), eq("I"), eq("{1,2}"), eq("{1,2}"),
                eq("I(1,2)"), eq(false), eq(false));
        ArgumentCaptor<Map<String, Object>> freeze = ArgumentCaptor.forClass(Map.class);
        verify(adjudicationMapper).insertFreezeSnapshot(freeze.capture());
        assertThat((String) freeze.getValue().get("payload")).contains("I(1,2)");
    }

    @Test
    void 最终关系为空时仍可冻结为零关系() {
        stubFinalFreezeRelations(List.of());

        FreezeVO vo = service.freeze(ADJUDICATOR, DOC_ID, null);

        assertThat(vo.relationCount()).isZero();
        assertThat(vo.propositionCount()).isEqualTo(2);
        assertThat(vo.taskStatus()).isEqualTo("FROZEN");
        verify(adjudicationMapper, org.mockito.Mockito.never()).insertFinalRelation(
                anyLong(), any(), any(), any(), any(), org.mockito.ArgumentMatchers.anyBoolean(),
                org.mockito.ArgumentMatchers.anyBoolean());
    }

    @Test
    void 定稿命题标签非法时冻结返回9002() {
        stubFinalFreeze();
        List<ComparisonAligner.Item> round1Items = List.of(
                item("P1", "PROPOSITION", false, propForm(101, "甲乙", "SF", 0, 10)),
                item("P2", "PROPOSITION", false, propForm(101, "丙丁", "GF", 10, 20)));
        when(comparisonService.resolvePropositions(eq(round1Items), any())).thenReturn(List.of(
                new ResolvedProposition("P1", 0, 10, "甲乙", "GM"),
                new ResolvedProposition("P2", 10, 20, "丙丁", "GF")));

        BusinessException ex = catchThrowableOfType(BusinessException.class,
                () -> service.freeze(ADJUDICATOR, DOC_ID, null));

        assertThat(ex.getCode()).isEqualTo(9002);
        assertThat(ex.getMessage()).contains("GM 必须选择二级标签");
        verify(adjudicationMapper, org.mockito.Mockito.never()).insertFreezeSnapshot(anyMap());
    }
}
