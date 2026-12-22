package com.xilitai.export;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xilitai.adjudication.mapper.AdjudicationMapper;
import com.xilitai.adjudication.mapper.AdjudicationMapper.DecisionRow;
import com.xilitai.adjudication.mapper.AdjudicationMapper.SubmissionRow;
import com.xilitai.adjudication.service.ComparisonAligner;
import com.xilitai.adjudication.service.ComparisonService;
import com.xilitai.adjudication.service.ComparisonService.AlignedRound;
import com.xilitai.common.security.AuthUserContext;
import com.xilitai.common.security.SecurityService;
import com.xilitai.common.web.BusinessException;
import com.xilitai.common.web.ErrorCode;
import com.xilitai.common.web.PageVO;
import com.xilitai.export.mapper.ExportMapper;
import com.xilitai.export.mapper.ExportMapper.FrozenDocRow;
import com.xilitai.export.mapper.ExportMapper.QualityReportRow;
import com.xilitai.export.service.QualityStatService;
import com.xilitai.export.vo.QualityReportVO;
import com.xilitai.export.vo.QualityStatItemVO;
import com.xilitai.export.vo.QualityStatsVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** UC-18 标注质量统计行为测试（三维度、两位小数、样本阈值、裁定完成率、历史报表归档）。 */
@ExtendWith(MockitoExtension.class)
class QualityStatServiceTest {

    private static final AuthUserContext ADMIN = new AuthUserContext(1L, List.of("ADMIN"), "ADMIN");
    private static final AuthUserContext ADJUDICATOR = new AuthUserContext(9L, List.of("ADJUDICATOR"), "ADJUDICATOR");
    private static final LocalDateTime T = LocalDateTime.of(2026, 12, 20, 10, 0);
    private static final long REPORT_ID = 501L;

    @Mock
    private ExportMapper exportMapper;
    @Mock
    private AdjudicationMapper adjudicationMapper;
    @Mock
    private ComparisonService comparisonService;
    @Mock
    private SecurityService securityService;

    private QualityStatService service;

    @BeforeEach
    void setUp() {
        service = new QualityStatService(exportMapper, adjudicationMapper, comparisonService, securityService,
                new ObjectMapper().findAndRegisterModules(), 5);
        List<SubmissionRow> subs7 = subs(7L, 11L, 12L);
        List<SubmissionRow> subs8 = subs(8L, 21L, 22L);
        lenient().when(adjudicationMapper.listSubmissions(7L)).thenReturn(subs7);
        lenient().when(adjudicationMapper.listSubmissions(8L)).thenReturn(subs8);
        lenient().when(comparisonService.buildRound(anyInt(), anyList())).thenAnswer(inv -> {
            int round = inv.getArgument(0);
            List<SubmissionRow> rows = inv.getArgument(1);
            long docId = rows.get(0).docId();
            if (docId == 7L) {
                return round == 1
                        ? new AlignedRound(1, rows, List.of(), new ComparisonAligner.Aligned(propItems(6, 1, 71L, 72L), List.of()))
                        : new AlignedRound(2, rows, List.of(), new ComparisonAligner.Aligned(List.of(), relItems(5, 1, 73L, 74L)));
            }
            return round == 1
                    ? new AlignedRound(1, rows, List.of(), new ComparisonAligner.Aligned(propItems(3, 0, 81L, 82L), List.of()))
                    : new AlignedRound(2, rows, List.of(), new ComparisonAligner.Aligned(List.of(), relItems(2, 0, 83L, 84L)));
        });
        lenient().doAnswer(inv -> {
            Map<String, Object> param = inv.getArgument(0);
            param.put("reportId", REPORT_ID);
            return 1;
        }).when(exportMapper).insertQualityReport(any());
    }

    @Test
    void docDimensionReturnsAgreementPerDocument() {
        when(exportMapper.listFrozenDocs(isNull(), isNull(), isNull(), isNull(), isNull()))
                .thenReturn(List.of(doc7(), doc8()));

        QualityStatsVO vo = service.stats(ADMIN, null, null, null, null);

        assertThat(vo.dimension()).isEqualTo("TASK");
        List<QualityStatItemVO> items = vo.items();
        // dimension 缺省为 TASK：只有一个汇总项
        assertThat(items).hasSize(1);
        assertThat(items.get(0).docId()).isNull();
        assertThat(vo.comparableThreshold()).isEqualTo(5);
        assertThat(vo.reportId()).isEqualTo(REPORT_ID);

        QualityStatsVO doc = service.stats(ADMIN, null, null, null, "DOC");
        assertThat(doc.items()).hasSize(2);
        QualityStatItemVO d7 = doc.items().get(0);
        assertThat(d7.docId()).isEqualTo(7L);
        assertThat(d7.propositionAgreement()).isEqualTo(0.83);
        assertThat(d7.relationAgreement()).isEqualTo(0.8);
        assertThat(d7.itemAgreement()).isEqualTo(0.82);
        assertThat(d7.sampleSize()).isEqualTo(11);
        assertThat(d7.comparable()).isTrue();
        assertThat(d7.annotatorIds()).containsExactly(11L, 12L);
        assertThat(d7.submittedVersionCount()).isEqualTo(4);
        assertThat(d7.completelyConsistent()).isFalse();
        assertThat(d7.adjudicationStatus()).isEqualTo("FROZEN");
        assertThat(d7.conflictByLabel()).isEqualTo(Map.of("SF", 1));
        assertThat(d7.conflictByRelationType()).isEqualTo(Map.of("S", 1, "A", 1));
        assertThat(d7.annotationCount()).isNull();
        // 2 个分歧条目尚无落库裁定：0/2
        assertThat(d7.adjudicationCompletionRate()).isEqualTo(0.0);
        assertThat(d7.averageProcessingMinutes()).isEqualTo(0.0);

        QualityStatItemVO d8 = doc.items().get(1);
        assertThat(d8.sampleSize()).isEqualTo(5);
        // 样本量等于默认阈值 5：可比
        assertThat(d8.comparable()).isTrue();
        assertThat(d8.propositionAgreement()).isEqualTo(1.0);
        assertThat(d8.relationAgreement()).isEqualTo(1.0);
        assertThat(d8.itemAgreement()).isEqualTo(1.0);
        assertThat(d8.submittedVersionCount()).isEqualTo(4);
        assertThat(d8.completelyConsistent()).isTrue();
        assertThat(d8.conflictByLabel()).isEmpty();
        assertThat(d8.conflictByRelationType()).isEmpty();
        assertThat(doc.frozenDocCount()).isEqualTo(2);
        assertThat(doc.completelyConsistentDocCount()).isEqualTo(1);
    }

    @Test
    void lowSampleBelowConfiguredThresholdStillReturnsNumericRates() {
        QualityStatService strict = new QualityStatService(exportMapper, adjudicationMapper, comparisonService,
                securityService, new ObjectMapper().findAndRegisterModules(), 6);
        when(exportMapper.listFrozenDocs(isNull(), isNull(), isNull(), isNull(), isNull()))
                .thenReturn(List.of(doc7(), doc8()));

        QualityStatsVO vo = strict.stats(ADMIN, null, null, null, "DOC");

        assertThat(vo.comparableThreshold()).isEqualTo(6);
        QualityStatItemVO d7 = vo.items().get(0);
        assertThat(d7.sampleSize()).isEqualTo(11);
        assertThat(d7.comparable()).isTrue();
        QualityStatItemVO d8 = vo.items().get(1);
        assertThat(d8.sampleSize()).isEqualTo(5);
        assertThat(d8.comparable()).isFalse();
        // 样本不足只是标记不可比，一致率数值照常给出
        assertThat(d8.propositionAgreement()).isEqualTo(1.0);
        assertThat(d8.relationAgreement()).isEqualTo(1.0);
        assertThat(d8.itemAgreement()).isEqualTo(1.0);
    }

    @Test
    void taskDimensionAggregatesCountsBeforeRatios() {
        when(exportMapper.listFrozenDocs(isNull(), isNull(), isNull(), isNull(), isNull()))
                .thenReturn(List.of(doc7(), doc8()));

        QualityStatsVO vo = service.stats(ADMIN, null, null, null, "TASK");

        assertThat(vo.items()).hasSize(1);
        QualityStatItemVO item = vo.items().get(0);
        // 8/9、6/7、14/16，不是两项一致率的平均
        assertThat(item.propositionAgreement()).isEqualTo(0.89);
        assertThat(item.relationAgreement()).isEqualTo(0.86);
        assertThat(item.itemAgreement()).isEqualTo(0.88);
        assertThat(item.sampleSize()).isEqualTo(16);
        assertThat(item.comparable()).isTrue();
        assertThat(item.annotatorIds()).containsExactly(11L, 12L, 21L, 22L);
        assertThat(item.submittedVersionCount()).isEqualTo(8);
        assertThat(item.completelyConsistent()).isFalse();
        assertThat(item.conflictByLabel()).isEqualTo(Map.of("SF", 1));
        assertThat(item.conflictByRelationType()).isEqualTo(Map.of("S", 1, "A", 1));
    }

    @Test
    void annotatorDimensionSplitsItemsPerAnnotator() {
        when(exportMapper.listFrozenDocs(isNull(), isNull(), isNull(), isNull(), isNull()))
                .thenReturn(List.of(doc7()));

        QualityStatsVO vo = service.stats(ADMIN, null, null, null, "ANNOTATOR");

        assertThat(vo.dimension()).isEqualTo("ANNOTATOR");
        assertThat(vo.items()).hasSize(2);
        assertThat(vo.items().get(0).annotatorIds()).containsExactly(11L);
        assertThat(vo.items().get(1).annotatorIds()).containsExactly(12L);
        assertThat(vo.items().get(0).sampleSize()).isEqualTo(11);
        assertThat(vo.items().get(0).comparable()).isTrue();
        assertThat(vo.items().get(0).annotationCount()).isEqualTo(11);
        assertThat(vo.items().get(0).adoptedCount()).isEqualTo(9);
        assertThat(vo.items().get(0).adoptionRate()).isEqualTo(0.82);
        assertThat(vo.items().get(1).annotationCount()).isEqualTo(11);
    }

    @Test
    void unspecifiedDimensionDefaultsToTaskAndPersistsSnapshotOnEveryCall() {
        when(exportMapper.listFrozenDocs(isNull(), isNull(), isNull(), isNull(), isNull()))
                .thenReturn(List.of(doc7()));

        QualityStatsVO vo = service.stats(ADMIN, null, null, null, " ");
        service.stats(ADMIN, null, null, null, " ");

        assertThat(vo.dimension()).isEqualTo("TASK");
        verify(exportMapper, times(2)).insertQualityStat(3L, 7L, 5, 6, 4, 5, 11);
        verify(exportMapper, times(0)).countQualityStat(7L);
        verify(exportMapper, times(2)).insertQualityReport(any());
    }

    @Test
    void invalidDimensionAndDateRangeAreRejected() {
        BusinessException dim = catchThrowableOfType(() -> service.stats(ADMIN, null, null, null, "CLASS"),
                BusinessException.class);
        assertThat(dim.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR);

        BusinessException range = catchThrowableOfType(() -> service.stats(ADMIN, null,
                LocalDate.of(2026, 12, 22), LocalDate.of(2026, 12, 20), "DOC"), BusinessException.class);
        assertThat(range.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR);
    }

    @Test
    void adjudicatorIsRestrictedToAssignedDocuments() {
        when(exportMapper.listFrozenDocs(isNull(), isNull(), isNull(), eq(9L), isNull())).thenReturn(List.of(doc7()));

        QualityStatsVO vo = service.stats(ADJUDICATOR, null, null, null, "DOC");

        verify(exportMapper).listFrozenDocs(eq(null), eq(null), eq(null), eq(9L), eq(null));
        assertThat(vo.items()).hasSize(1);
    }

    @Test
    void dateRangeIsConvertedToHalfOpenInterval() {
        when(exportMapper.listFrozenDocs(eq(3L), eq(LocalDate.of(2026, 12, 20).atStartOfDay()),
                eq(LocalDate.of(2026, 12, 22).plusDays(1).atStartOfDay()), isNull(), isNull())).thenReturn(List.of());

        QualityStatsVO vo = service.stats(ADMIN, 3L, LocalDate.of(2026, 12, 20), LocalDate.of(2026, 12, 22), "DOC");

        assertThat(vo.items()).isEmpty();
        assertThat(vo.frozenDocCount()).isZero();
        assertThat(vo.from()).isEqualTo(LocalDate.of(2026, 12, 20));
        assertThat(vo.to()).isEqualTo(LocalDate.of(2026, 12, 22));
    }

    @Test
    void annotatorFilterIsPassedToQueryAndLimitsAnnotatorDimension() {
        when(exportMapper.listFrozenDocs(isNull(), isNull(), isNull(), isNull(), eq(11L)))
                .thenReturn(List.of(doc7()));

        QualityStatsVO vo = service.stats(ADMIN, null, null, null, "ANNOTATOR", 11L);

        verify(exportMapper).listFrozenDocs(eq(null), eq(null), eq(null), eq(null), eq(11L));
        assertThat(vo.annotatorId()).isEqualTo(11L);
        assertThat(vo.items()).hasSize(1);
        assertThat(vo.items().get(0).annotatorIds()).containsExactly(11L);
        assertThat(vo.items().get(0).annotationCount()).isEqualTo(11);
    }

    @Test
    void completionRateAndProcessingMinutesAreComputedFromDecisions() {
        // doc7 冻结比最早提交晚 15 分钟
        FrozenDocRow late = new FrozenDocRow(7L, 3L, "TASK-20261201-01", "（2026）京01民终1234号", "v1",
                "GUIDE-2026.1", T.plusMinutes(15));
        when(exportMapper.listFrozenDocs(isNull(), isNull(), isNull(), isNull(), isNull()))
                .thenReturn(List.of(late));
        DecisionRow decided = new DecisionRow("K0", "SELECT_VERSION", null, null, null, null, null, null, null);
        DecisionRow irrelevant = new DecisionRow("NOT_A_CONFLICT", "SELECT_VERSION", null, null, null, null, null,
                null, null);
        when(adjudicationMapper.listDecisions(7L, 1, "PROPOSITION")).thenReturn(List.of(decided, irrelevant));
        when(adjudicationMapper.listDecisions(7L, 2, "RELATION")).thenReturn(List.of());

        QualityStatsVO vo = service.stats(ADMIN, null, null, null, "DOC");

        QualityStatItemVO d7 = vo.items().get(0);
        // 命题 1 个冲突已裁定、关系 1 个冲突未裁定：1/2
        assertThat(d7.adjudicationCompletionRate()).isEqualTo(0.5);
        assertThat(d7.averageProcessingMinutes()).isEqualTo(15.0);
    }

    @Test
    void statsArchiveSnapshotListsReportsAndReadsReportBack() {
        when(exportMapper.listFrozenDocs(eq(3L), isNull(), isNull(), isNull(), isNull()))
                .thenReturn(List.of(doc7(), doc8()));
        List<String> capturedSnapshot = new ArrayList<>();
        doAnswer(inv -> {
            Map<String, Object> param = inv.getArgument(0);
            capturedSnapshot.add((String) param.get("metricSnapshot"));
            assertThat(param.get("generatedBy")).isEqualTo(1L);
            assertThat(param.get("frozenDocCount")).isEqualTo(2);
            assertThat(param.get("completelyConsistentDocCount")).isEqualTo(1);
            param.put("reportId", REPORT_ID);
            return 1;
        }).when(exportMapper).insertQualityReport(any());

        QualityStatsVO first = service.stats(ADMIN, 3L, null, null, "TASK");
        assertThat(first.reportId()).isEqualTo(REPORT_ID);
        assertThat(capturedSnapshot).hasSize(1);
        assertThat(capturedSnapshot.get(0)).contains("\"dimension\":\"TASK\"")
                .contains("\"completelyConsistentDocCount\":1");

        when(exportMapper.countQualityReports(eq(3L), isNull(), isNull(), isNull(), isNull())).thenReturn(1L);
        when(exportMapper.listQualityReports(eq(3L), isNull(), isNull(), isNull(), isNull(), eq(0), eq(10)))
                .thenReturn(List.of(new QualityReportRow(REPORT_ID, "TASK", 3L, null, null, null, T, 2, 1,
                        capturedSnapshot.get(0), 1L)));
        PageVO<QualityReportVO> page = service.listReports(ADMIN, 3L, null, null, null, null, 1, 10);
        assertThat(page.total()).isEqualTo(1);
        assertThat(page.items()).hasSize(1);
        assertThat(page.items().get(0).reportId()).isEqualTo(REPORT_ID);
        assertThat(page.items().get(0).statTime()).isEqualTo(T);
        assertThat(page.items().get(0).generatedBy()).isEqualTo(1L);

        when(exportMapper.findQualityReport(REPORT_ID)).thenReturn(new QualityReportRow(REPORT_ID, "TASK", 3L,
                null, null, null, T, 2, 1, capturedSnapshot.get(0), 1L));
        QualityStatsVO archived = service.getReport(ADMIN, REPORT_ID);
        assertThat(archived.reportId()).isEqualTo(REPORT_ID);
        assertThat(archived.items()).hasSize(1);
        assertThat(archived.items().get(0).propositionAgreement()).isEqualTo(0.89);
        assertThat(archived.frozenDocCount()).isEqualTo(2);
        assertThat(archived.comparableThreshold()).isEqualTo(5);
    }

    @Test
    void archivedReportMissingOrCorruptIsRejected() {
        when(exportMapper.findQualityReport(404L)).thenReturn(null);
        BusinessException missing = catchThrowableOfType(() -> service.getReport(ADMIN, 404L), BusinessException.class);
        assertThat(missing.getErrorCode()).isEqualTo(ErrorCode.NOT_FOUND);

        when(exportMapper.findQualityReport(405L)).thenReturn(new QualityReportRow(405L, "TASK", 3L, null, null,
                null, T, 0, 0, "{bad-json", 1L));
        BusinessException corrupt = catchThrowableOfType(() -> service.getReport(ADMIN, 405L), BusinessException.class);
        assertThat(corrupt.getErrorCode()).isEqualTo(ErrorCode.INTERNAL_ERROR);
    }

    @Test
    void archiveFailureDoesNotBreakStats() {
        when(exportMapper.listFrozenDocs(isNull(), isNull(), isNull(), isNull(), isNull()))
                .thenReturn(List.of(doc7()));
        org.mockito.Mockito.doThrow(new RuntimeException("db down"))
                .when(exportMapper).insertQualityReport(any());

        QualityStatsVO vo = service.stats(ADMIN, null, null, null, "DOC");

        assertThat(vo.reportId()).isNull();
        assertThat(vo.items()).hasSize(1);
    }

    // ------------------------------------------------------------------ fixtures

    private static FrozenDocRow doc7() {
        return new FrozenDocRow(7L, 3L, "TASK-20261201-01", "（2026）京01民终1234号", "v1", "GUIDE-2026.1", T);
    }

    private static FrozenDocRow doc8() {
        return new FrozenDocRow(8L, 3L, "TASK-20261201-01", "（2026）京01民终1235号", "v1", "GUIDE-2026.1",
                T.plusHours(1));
    }

    private static List<SubmissionRow> subs(long docId, long a1, long a2) {
        List<SubmissionRow> rows = new ArrayList<>();
        rows.add(new SubmissionRow(docId * 10 + 1, 3L, docId, a1, "甲", "PROPOSITION", 1, "{}", T));
        rows.add(new SubmissionRow(docId * 10 + 2, 3L, docId, a2, "乙", "PROPOSITION", 1, "{}", T));
        rows.add(new SubmissionRow(docId * 10 + 3, 3L, docId, a1, "甲", "RELATION", 1, "{}", T));
        rows.add(new SubmissionRow(docId * 10 + 4, 3L, docId, a2, "乙", "RELATION", 1, "{}", T));
        return rows;
    }

    /** total 条命题对齐条目，其中 conflict 条为分歧条目。 */
    private static List<ComparisonAligner.Item> propItems(int total, int conflict, Long a1, Long a2) {
        List<ComparisonAligner.Item> items = new ArrayList<>();
        for (int i = 0; i < total; i++) {
            boolean isConflict = i < conflict;
            List<ComparisonAligner.Form> forms = new ArrayList<>();
            if (a1 != null) {
                forms.add(new ComparisonAligner.Form(a1, true, isConflict ? "甲" : "同一", "SF",
                        null, null, null, 0, 2));
                forms.add(new ComparisonAligner.Form(a2, true, isConflict ? "乙" : "同一", "SF",
                        null, null, null, 0, 2));
            }
            items.add(new ComparisonAligner.Item("K" + i, "PROPOSITION", isConflict, forms));
        }
        return items;
    }

    /** total 条关系对齐条目，其中 conflict 条为分歧条目。 */
    private static List<ComparisonAligner.Item> relItems(int total, int conflict, Long a1, Long a2) {
        List<ComparisonAligner.Item> items = new ArrayList<>();
        for (int i = 0; i < total; i++) {
            boolean isConflict = i < conflict;
            List<ComparisonAligner.Form> forms = new ArrayList<>();
            if (a1 != null) {
                forms.add(new ComparisonAligner.Form(a1, true, "S(1,2)", null,
                        "S", "1", "2", null, null));
                forms.add(new ComparisonAligner.Form(a2, true, isConflict ? "A(1,2)" : "S(1,2)", null,
                        isConflict ? "A" : "S", "1", "2", null, null));
            }
            items.add(new ComparisonAligner.Item("R" + i, "RELATION", isConflict, forms));
        }
        return items;
    }
}
