package com.xilitai.export;

import com.xilitai.adjudication.service.FrozenSnapshotQueryService;
import com.xilitai.adjudication.service.FrozenSnapshotQueryService.FrozenProposition;
import com.xilitai.adjudication.service.FrozenSnapshotQueryService.FrozenRelation;
import com.xilitai.adjudication.service.FrozenSnapshotQueryService.FrozenSampleContent;
import com.xilitai.common.security.AuthUserContext;
import com.xilitai.common.security.SecurityService;
import com.xilitai.common.web.BusinessException;
import com.xilitai.common.web.ErrorCode;
import com.xilitai.export.dto.ExportBatchRequest;
import com.xilitai.export.dto.ExportCreateRequest;
import com.xilitai.export.mapper.ExportMapper;
import com.xilitai.export.mapper.ExportMapper.ExportLogRow;
import com.xilitai.export.mapper.ExportMapper.ExportPartRow;
import com.xilitai.export.mapper.ExportMapper.FrozenDocRow;
import com.xilitai.export.service.ExportRenderer;
import com.xilitai.export.service.ExportService;
import com.xilitai.export.service.QualityStatService;
import com.xilitai.export.vo.ExportRecordVO;
import com.xilitai.export.vo.ExportScopeSummaryVO;
import com.xilitai.export.vo.ExportTaskVO;
import com.xilitai.export.vo.QualityStatsVO;
import com.xilitai.task.mapper.DocumentMapper;
import com.xilitai.task.model.DocumentRecord;
import com.xilitai.task.service.AssignmentService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** UC-17 导出成果行为测试（导出留痕、命名、格式、批量/报表导出、下载与权限）。 */
@ExtendWith(MockitoExtension.class)
class ExportServiceTest {

    private static final AuthUserContext ADMIN = new AuthUserContext(1L, List.of("ADMIN"), "ADMIN");
    private static final AuthUserContext ADJUDICATOR = new AuthUserContext(9L, List.of("ADJUDICATOR"), "ADJUDICATOR");
    private static final long DOC_ID = 7L;
    private static final long TASK_ID = 3L;

    @Mock
    private ExportMapper exportMapper;
    @Mock
    private DocumentMapper documentMapper;
    @Mock
    private SecurityService securityService;
    @Mock
    private AssignmentService assignmentService;
    @Mock
    private FrozenSnapshotQueryService frozenSnapshotQueryService;
    @Mock
    private QualityStatService qualityStatService;

    @TempDir
    Path exportDir;

    private ExportService service;

    @BeforeEach
    void setUp() {
        service = new ExportService(exportMapper, documentMapper, securityService, assignmentService,
                frozenSnapshotQueryService, new ExportRenderer(), qualityStatService, exportDir.toString(), 50);
        lenient().when(documentMapper.findById(DOC_ID)).thenReturn(document());
        lenient().when(exportMapper.countFreeze(DOC_ID)).thenReturn(1);
        lenient().when(exportMapper.findFrozenDoc(DOC_ID))
                .thenReturn(new FrozenDocRow(DOC_ID, TASK_ID, "TASK-20261201-01", "（2026）京01民终1234号",
                        "v1", "GUIDE-2026.1", LocalDateTime.of(2026, 12, 20, 10, 0)));
        lenient().when(frozenSnapshotQueryService.load(DOC_ID)).thenReturn(content());
        lenient().when(exportMapper.countByDocAndFileName(eq(DOC_ID), anyString())).thenReturn(0);
        lenient().when(exportMapper.countByFileName(anyString())).thenReturn(0);
        lenient().when(exportMapper.countTask(TASK_ID)).thenReturn(1);
        lenient().doAnswer(invocation -> {
            Map<String, Object> param = invocation.getArgument(0);
            param.put("exportId", 42L);
            return 1;
        }).when(exportMapper).insertExport(any());
        lenient().doAnswer(invocation -> {
            Map<String, Object> param = invocation.getArgument(0);
            param.put("partId", 1L);
            return 1;
        }).when(exportMapper).insertExportPart(any());
    }

    @Test
    void createJsonWritesFileAndMarksDone() {
        ExportTaskVO vo = service.create(ADMIN, DOC_ID,
                new ExportCreateRequest(List.of("JSON"), null, null, true, null));

        assertThat(vo.exportId()).isEqualTo(42L);
        assertThat(vo.status()).isEqualTo("DONE");
        assertThat(vo.docId()).isEqualTo(DOC_ID);
        assertThat(vo.taskId()).isEqualTo(TASK_ID);
        assertThat(vo.scope()).isEqualTo("DOCUMENT");
        assertThat(vo.formats()).containsExactly("JSON");
        assertThat(vo.fileName()).startsWith("TASK-20261201-01_（2026）京01民终1234号_v1_").endsWith(".json");
        verify(securityService).requireAnyRole(ADMIN, "ADMIN", "ADJUDICATOR");

        ArgumentCaptor<String> path = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> sha = ArgumentCaptor.forClass(String.class);
        verify(exportMapper).markDone(eq(42L), path.capture(), anyLong(), sha.capture(), any(), any());
        assertThat(Files.exists(Path.of(path.getValue()))).isTrue();
        assertThat(sha.getValue()).hasSize(64);

        byte[] json = readFile(path.getValue());
        String text = new String(json, StandardCharsets.UTF_8);
        assertThat(text).contains("\"doc_id\" : 7").contains("GUIDE-2026.1").contains("\"relations\"")
                .contains("\"layout\"");
    }

    @Test
    void createMultiFormatBuildsZipWithEachArtifact() throws Exception {
        ExportTaskVO vo = service.create(ADMIN, DOC_ID,
                new ExportCreateRequest(List.of("JSON", "XLSX", "SVG", "PNG", "JPG", "ZIP"), null, "我的导出",
                        true, null));

        assertThat(vo.fileName()).isEqualTo("我的导出.zip");
        ArgumentCaptor<String> path = ArgumentCaptor.forClass(String.class);
        verify(exportMapper).markDone(eq(42L), path.capture(), anyLong(), anyString(), any(), any());
        assertThat(zipNames(path.getValue())).contains("export.json", "propositions.xlsx", "argument-diagram.svg",
                "argument-diagram.png", "argument-diagram.jpg");
    }

    @Test
    void createWithoutFrozenSnapshotIsRejected() {
        when(exportMapper.countFreeze(DOC_ID)).thenReturn(0);
        BusinessException ex = catchThrowableOfType(() -> service.create(ADMIN, DOC_ID,
                new ExportCreateRequest(List.of("JSON"), null, null, true, null)), BusinessException.class);
        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.ADJUDICATION_STATUS_INVALID);
        assertThat(ex.getMessage()).contains("定稿冻结");
        verify(exportMapper, never()).insertExport(any());
    }

    @Test
    void createRejectsInvalidFormatsAndScope() {
        BusinessException empty = catchThrowableOfType(() -> service.create(ADMIN, DOC_ID,
                new ExportCreateRequest(List.of(), null, null, true, null)), BusinessException.class);
        assertThat(empty.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR);

        BusinessException bad = catchThrowableOfType(() -> service.create(ADMIN, DOC_ID,
                new ExportCreateRequest(List.of("PDF"), null, null, true, null)), BusinessException.class);
        assertThat(bad.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR);

        BusinessException scope = catchThrowableOfType(() -> service.create(ADMIN, DOC_ID,
                new ExportCreateRequest(List.of("JSON"), "TASK", null, true, null)), BusinessException.class);
        assertThat(scope.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR);
        assertThat(scope.getMessage()).contains("DOCUMENT");
    }

    @Test
    void createRejectsGuideVersionDifferentFromFrozenSnapshot() {
        BusinessException ex = catchThrowableOfType(() -> service.create(ADMIN, DOC_ID,
                new ExportCreateRequest(List.of("JSON"), null, null, null, "GUIDE-OTHER")), BusinessException.class);
        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR);
        assertThat(ex.getMessage()).contains("指南版本与冻结版本不一致");
        verify(exportMapper, never()).insertExport(any());
    }

    @Test
    void explicitDiagramFormatHonorsIncludeRelationDiagramFalse() {
        service.create(ADMIN, DOC_ID,
                new ExportCreateRequest(List.of("SVG"), null, null, false, "GUIDE-2026.1"));

        ArgumentCaptor<String> path = ArgumentCaptor.forClass(String.class);
        verify(exportMapper).markDone(eq(42L), path.capture(), anyLong(), anyString(), any(), any());
        String svg = new String(readFile(path.getValue()), StandardCharsets.UTF_8);
        assertThat(svg).contains("本次导出未包含关系图");
    }

    @Test
    void adjudicatorMustBeAssignedToTheDocument() {
        when(assignmentService.requireActiveAssignment(TASK_ID, DOC_ID, 9L, "ADJUDICATOR"))
                .thenThrow(new BusinessException(ErrorCode.FORBIDDEN, "该用户在此文书上没有生效分配"));

        BusinessException ex = catchThrowableOfType(() -> service.create(ADJUDICATOR, DOC_ID,
                new ExportCreateRequest(List.of("JSON"), null, null, null, null)), BusinessException.class);
        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN);
        verify(exportMapper, never()).insertExport(any());
    }

    @Test
    void duplicateFileNameGetsNumericSuffix() {
        when(exportMapper.countByDocAndFileName(eq(DOC_ID), anyString()))
                .thenAnswer(inv -> "我的导出.json".equals(inv.getArgument(1)) ? 1 : 0);

        ExportTaskVO vo = service.create(ADMIN, DOC_ID,
                new ExportCreateRequest(List.of("JSON"), null, "我的导出", null, null));

        assertThat(vo.fileName()).isEqualTo("我的导出_01.json");
    }

    @Test
    void getReturnsFileUrlOnlyWhenDone() {
        when(exportMapper.findById(42L)).thenReturn(row("DOCUMENT", DOC_ID, TASK_ID, "DONE", "/tmp/x_导出.json", 1L));
        ExportRecordVO done = service.get(ADMIN, 42L);
        assertThat(done.fileUrl()).isEqualTo("/api/v1/exports/42/file");
        assertThat(done.formats()).containsExactly("JSON");
        assertThat(done.sha256()).hasSize(64);
        assertThat(done.scope()).isEqualTo("DOCUMENT");
        assertThat(done.taskId()).isEqualTo(TASK_ID);
        assertThat(done.parts()).isEmpty();

        when(exportMapper.findById(42L)).thenReturn(row("DOCUMENT", DOC_ID, TASK_ID, "PENDING", null, 1L));
        assertThat(service.get(ADMIN, 42L).fileUrl()).isNull();
    }

    @Test
    void getListsPartsForMultiPartBatchAndHidesSingleFileUrl() {
        when(exportMapper.findById(42L)).thenReturn(row("TASK", null, TASK_ID, "DONE", null, 1L));
        when(exportMapper.listParts(42L)).thenReturn(List.of(
                new ExportPartRow(1L, 42L, 1, "task3_part01.zip", "/tmp/p1", 100L, "a".repeat(64)),
                new ExportPartRow(2L, 42L, 2, "task3_part02.zip", "/tmp/p2", 80L, "b".repeat(64))));

        ExportRecordVO record = service.get(ADMIN, 42L);

        assertThat(record.fileUrl()).isNull();
        assertThat(record.parts()).hasSize(2);
        assertThat(record.parts().get(0).fileUrl()).isEqualTo("/api/v1/exports/42/parts/1");
        assertThat(record.parts().get(1).fileName()).isEqualTo("task3_part02.zip");
        assertThat(record.scope()).isEqualTo("TASK");
    }

    @Test
    void downloadIsRejectedUntilDone() {
        when(exportMapper.findById(42L)).thenReturn(row("DOCUMENT", DOC_ID, TASK_ID, "PENDING", null, 1L));
        BusinessException ex = catchThrowableOfType(() -> service.download(ADMIN, 42L), BusinessException.class);
        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.ADJUDICATION_STATUS_INVALID);
    }

    @Test
    void downloadRejectsMultiPartExportAndAllowsPartDownload() throws Exception {
        Path partFile = exportDir.resolve("part1.zip");
        Files.writeString(partFile, "part-one-bytes", StandardCharsets.UTF_8);
        when(exportMapper.findById(42L)).thenReturn(row("TASK", null, TASK_ID, "DONE", null, 1L));
        when(exportMapper.listParts(42L)).thenReturn(List.of(
                new ExportPartRow(1L, 42L, 1, "part01.zip", partFile.toString(), 14L, "a".repeat(64)),
                new ExportPartRow(2L, 42L, 2, "part02.zip", partFile.toString(), 14L, "b".repeat(64))));

        BusinessException ex = catchThrowableOfType(() -> service.download(ADMIN, 42L), BusinessException.class);
        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.ADJUDICATION_STATUS_INVALID);
        assertThat(ex.getMessage()).contains("分片");

        when(exportMapper.findPart(42L, 1)).thenReturn(
                new ExportPartRow(1L, 42L, 1, "part01.zip", partFile.toString(), 14L, "a".repeat(64)));
        ExportService.Download download = service.downloadPart(ADMIN, 42L, 1);
        assertThat(download.fileName()).isEqualTo("part01.zip");
        assertThat(new String(download.bytes(), StandardCharsets.UTF_8)).isEqualTo("part-one-bytes");
    }

    @Test
    void missingExportReturnsNotFound() {
        when(exportMapper.findById(404L)).thenReturn(null);
        BusinessException ex = catchThrowableOfType(() -> service.get(ADMIN, 404L), BusinessException.class);
        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.NOT_FOUND);
    }

    @Test
    void adjudicatorCannotAccessOtherUsersBatchExport() {
        when(exportMapper.findById(42L)).thenReturn(row("TASK", null, TASK_ID, "DONE", "/tmp/x.zip", 1L));
        BusinessException ex = catchThrowableOfType(() -> service.get(ADJUDICATOR, 42L), BusinessException.class);
        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN);
        assertThat(ex.getMessage()).contains("批量导出");
    }

    @Test
    void scopeSummaryForDocumentReturnsCountsAndGuideVersion() {
        ExportScopeSummaryVO summary = service.scopeSummary(ADMIN, DOC_ID, null, null, null);

        assertThat(summary.docId()).isEqualTo(DOC_ID);
        assertThat(summary.taskId()).isNull();
        assertThat(summary.docCount()).isEqualTo(1);
        assertThat(summary.propositionCount()).isEqualTo(2);
        assertThat(summary.relationCount()).isEqualTo(1);
        assertThat(summary.totalCount()).isEqualTo(3);
        assertThat(summary.guideVersion()).isEqualTo("GUIDE-2026.1");
    }

    @Test
    void scopeSummaryRequiresExactlyOneScope() {
        BusinessException both = catchThrowableOfType(() -> service.scopeSummary(ADMIN, DOC_ID, TASK_ID, null, null),
                BusinessException.class);
        assertThat(both.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR);
        BusinessException none = catchThrowableOfType(() -> service.scopeSummary(ADMIN, null, null, null, null),
                BusinessException.class);
        assertThat(none.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR);
    }

    @Test
    void createBatchTaskExportsZipWithManifest() throws Exception {
        when(exportMapper.listFrozenDocs(eq(TASK_ID), isNull(), isNull(), isNull(), isNull()))
                .thenReturn(List.of(frozenDoc7()));

        ExportTaskVO vo = service.createBatch(ADMIN, new ExportBatchRequest(List.of("JSON"), "TASK", TASK_ID,
                null, null, null, null, null, null, true, null));

        assertThat(vo.status()).isEqualTo("DONE");
        assertThat(vo.scope()).isEqualTo("TASK");
        assertThat(vo.taskId()).isEqualTo(TASK_ID);
        assertThat(vo.docId()).isNull();
        assertThat(vo.fileName()).startsWith("task3_").endsWith(".zip");
        ArgumentCaptor<String> path = ArgumentCaptor.forClass(String.class);
        verify(exportMapper).markDone(eq(42L), path.capture(), anyLong(), anyString(), any(), any());
        Set<String> names = zipNames(path.getValue());
        assertThat(names).contains("manifest.json");
        assertThat(names).anyMatch(n -> n.endsWith("/export.json"));
        String manifest = zipEntryText(path.getValue(), "manifest.json");
        assertThat(manifest).contains("\"taskId\" : 3").contains("\"scope\" : \"TASK\"")
                .contains("\"partNo\" : 1").contains("\"partCount\" : 1").contains("\"docId\" : 7");
        ArgumentCaptor<Map<String, Object>> partParam = ArgumentCaptor.forClass(Map.class);
        verify(exportMapper).insertExportPart(partParam.capture());
        assertThat(partParam.getValue().get("partNo")).isEqualTo(1);
    }

    @Test
    void createBatchTaskRejectsWhenNoFrozenDocumentsInScope() {
        when(exportMapper.listFrozenDocs(eq(TASK_ID), isNull(), isNull(), isNull(), isNull()))
                .thenReturn(List.of());
        BusinessException ex = catchThrowableOfType(() -> service.createBatch(ADMIN,
                new ExportBatchRequest(List.of("JSON"), "TASK", TASK_ID, null, null, null, null, null, null,
                        true, null)), BusinessException.class);
        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.ADJUDICATION_STATUS_INVALID);
        assertThat(ex.getMessage()).contains("没有已定稿冻结的文书");
        verify(exportMapper, never()).insertExport(any());
    }

    @Test
    void createBatchStatExportsXlsxWithAnnotatorFilter() throws Exception {
        QualityStatsVO stats = new QualityStatsVO("DOC", TASK_ID, LocalDate.of(2026, 12, 20),
                LocalDate.of(2026, 12, 22), 11L, LocalDateTime.of(2026, 12, 22, 12, 0),
                List.of(), 1, 0, 501L, 5);
        when(qualityStatService.stats(ADMIN, TASK_ID, LocalDate.of(2026, 12, 20), LocalDate.of(2026, 12, 22),
                "DOC", 11L)).thenReturn(stats);

        ExportTaskVO vo = service.createBatch(ADMIN, new ExportBatchRequest(List.of("XLSX"), "STAT", TASK_ID,
                LocalDate.of(2026, 12, 20), LocalDate.of(2026, 12, 22), "DOC", 11L, null, null, true, null));

        assertThat(vo.status()).isEqualTo("DONE");
        assertThat(vo.scope()).isEqualTo("STAT");
        assertThat(vo.fileName()).startsWith("quality-stats_DOC_").endsWith(".xlsx");
        ArgumentCaptor<String> path = ArgumentCaptor.forClass(String.class);
        verify(exportMapper).markDone(eq(42L), path.capture(), anyLong(), anyString(), any(), any());
        assertThat(Files.exists(Path.of(path.getValue()))).isTrue();
        verify(qualityStatService).stats(ADMIN, TASK_ID, LocalDate.of(2026, 12, 20), LocalDate.of(2026, 12, 22),
                "DOC", 11L);
    }

    @Test
    void createBatchStatRejectsNonReportFormats() {
        BusinessException ex = catchThrowableOfType(() -> service.createBatch(ADMIN,
                new ExportBatchRequest(List.of("PNG"), "STAT", TASK_ID, null, null, null, null, null, null,
                        true, null)), BusinessException.class);
        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR);
        assertThat(ex.getMessage()).contains("XLSX");
    }

    @Test
    void createBatchAsyncBeyondThresholdReturnsPending() throws Exception {
        ExportService asyncService = new ExportService(exportMapper, documentMapper, securityService,
                assignmentService, frozenSnapshotQueryService, new ExportRenderer(), qualityStatService,
                exportDir.toString(), 1);
        try {
            when(exportMapper.listFrozenDocs(eq(TASK_ID), isNull(), isNull(), isNull(), isNull()))
                    .thenReturn(List.of(frozenDoc7(), new FrozenDocRow(8L, TASK_ID, "TASK-20261201-01",
                            "（2026）京01民终1235号", "v1", "GUIDE-2026.1", LocalDateTime.of(2026, 12, 20, 11, 0))));
            when(frozenSnapshotQueryService.load(8L)).thenReturn(new FrozenSampleContent(8L,
                    "被告应当付款。", "GUIDE-2026.1", List.of(new FrozenProposition(1, 0, 6, "被告应当付款。", "SF")),
                    List.of()));

            ExportTaskVO vo = asyncService.createBatch(ADMIN, new ExportBatchRequest(List.of("JSON"), "TASK",
                    TASK_ID, null, null, null, null, null, null, true, null));

            assertThat(vo.status()).isEqualTo("PENDING");
            long deadline = System.currentTimeMillis() + 5000;
            while (System.currentTimeMillis() < deadline) {
                try {
                    verify(exportMapper).markDone(eq(42L), any(), anyLong(), anyString(), any(), any());
                    break;
                } catch (AssertionError notYet) {
                    Thread.sleep(50);
                }
            }
            verify(exportMapper).markDone(eq(42L), any(), anyLong(), anyString(), any(), any());
        } finally {
            asyncService.shutdown();
        }
    }

    // ------------------------------------------------------------------ fixtures

    private static DocumentRecord document() {
        DocumentRecord doc = new DocumentRecord();
        doc.setDocId(DOC_ID);
        doc.setTaskId(TASK_ID);
        doc.setCaseNo("（2026）京01民终1234号");
        doc.setDocVersion("v1");
        return doc;
    }

    private static FrozenDocRow frozenDoc7() {
        return new FrozenDocRow(DOC_ID, TASK_ID, "TASK-20261201-01", "（2026）京01民终1234号", "v1",
                "GUIDE-2026.1", LocalDateTime.of(2026, 12, 20, 10, 0));
    }

    private static FrozenSampleContent content() {
        List<FrozenProposition> props = new ArrayList<>();
        props.add(new FrozenProposition(1, 0, 6, "被告应当付款。", "SF"));
        props.add(new FrozenProposition(2, 6, 12, "原告主张成立。", "GF"));
        List<FrozenRelation> rels = new ArrayList<>();
        rels.add(new FrozenRelation(1, "S", "1", "2", "S(1,2)"));
        return new FrozenSampleContent(DOC_ID, "被告应当付款。原告主张成立。", "GUIDE-2026.1", props, rels);
    }

    private static ExportLogRow row(String scope, Long docId, Long taskId, String status, String filePath,
                                    Long requestedBy) {
        return new ExportLogRow(42L, scope, taskId, docId, "JSON", "GUIDE-2026.1", "导出.json", filePath,
                123L, "a".repeat(64), status, null, requestedBy, null, null, LocalDateTime.now());
    }

    private static byte[] readFile(String path) {
        try {
            return Files.readAllBytes(Path.of(path));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static Set<String> zipNames(String path) {
        Set<String> names = new LinkedHashSet<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(readFile(path)))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                names.add(entry.getName());
            }
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        return names;
    }

    private static String zipEntryText(String path, String wanted) {
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(readFile(path)))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (wanted.equals(entry.getName())) {
                    return new String(zip.readAllBytes(), StandardCharsets.UTF_8);
                }
            }
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        return null;
    }
}
