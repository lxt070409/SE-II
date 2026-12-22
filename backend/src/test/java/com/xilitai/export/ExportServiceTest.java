package com.xilitai.export;

import com.xilitai.adjudication.service.FrozenSnapshotQueryService;
import com.xilitai.adjudication.service.FrozenSnapshotQueryService.FrozenProposition;
import com.xilitai.adjudication.service.FrozenSnapshotQueryService.FrozenRelation;
import com.xilitai.adjudication.service.FrozenSnapshotQueryService.FrozenSampleContent;
import com.xilitai.common.security.AuthUserContext;
import com.xilitai.common.security.SecurityService;
import com.xilitai.common.web.BusinessException;
import com.xilitai.common.web.ErrorCode;
import com.xilitai.export.dto.ExportCreateRequest;
import com.xilitai.export.mapper.ExportMapper;
import com.xilitai.export.mapper.ExportMapper.ExportLogRow;
import com.xilitai.export.mapper.ExportMapper.FrozenDocRow;
import com.xilitai.export.service.ExportRenderer;
import com.xilitai.export.service.ExportService;
import com.xilitai.export.vo.ExportRecordVO;
import com.xilitai.export.vo.ExportTaskVO;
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
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** UC-17 导出成果行为测试（导出留痕、命名、格式、下载与权限）。 */
@ExtendWith(MockitoExtension.class)
class ExportServiceTest {

    private static final AuthUserContext ADMIN = new AuthUserContext(1L, List.of("ADMIN"), "ADMIN");
    private static final AuthUserContext ADJUDICATOR = new AuthUserContext(9L, List.of("ADJUDICATOR"), "ADJUDICATOR");
    private static final long DOC_ID = 7L;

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

    @TempDir
    Path exportDir;

    private ExportService service;

    @BeforeEach
    void setUp() {
        service = new ExportService(exportMapper, documentMapper, securityService, assignmentService,
                frozenSnapshotQueryService, new ExportRenderer(), exportDir.toString());
        lenient().when(documentMapper.findById(DOC_ID)).thenReturn(document());
        lenient().when(exportMapper.countFreeze(DOC_ID)).thenReturn(1);
        lenient().when(exportMapper.findFrozenDoc(DOC_ID))
                .thenReturn(new FrozenDocRow(DOC_ID, 3L, "TASK-20261201-01", "（2026）京01民终1234号",
                        "v1", "GUIDE-2026.1", LocalDateTime.of(2026, 12, 20, 10, 0)));
        lenient().when(frozenSnapshotQueryService.load(DOC_ID)).thenReturn(content());
        lenient().when(exportMapper.countByDocAndFileName(eq(DOC_ID), anyString())).thenReturn(0);
        lenient().doAnswer(invocation -> {
            Map<String, Object> param = invocation.getArgument(0);
            param.put("exportId", 42L);
            return 1;
        }).when(exportMapper).insertExport(any());
    }

    @Test
    void createJsonWritesFileAndMarksDone() {
        ExportTaskVO vo = service.create(ADMIN, DOC_ID,
                new ExportCreateRequest(List.of("JSON"), null, null, true, null));

        assertThat(vo.exportId()).isEqualTo(42L);
        assertThat(vo.status()).isEqualTo("PENDING");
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
        assertThat(text).contains("\"doc_id\" : 7").contains("GUIDE-2026.1").contains("\"relations\"");
    }

    @Test
    void createMultiFormatBuildsZipWithEachArtifact() throws Exception {
        ExportTaskVO vo = service.create(ADMIN, DOC_ID,
                new ExportCreateRequest(List.of("JSON", "XLSX", "SVG", "PNG", "JPG", "ZIP"), null, "我的导出",
                        true, null));

        assertThat(vo.fileName()).isEqualTo("我的导出.zip");
        ArgumentCaptor<String> path = ArgumentCaptor.forClass(String.class);
        verify(exportMapper).markDone(eq(42L), path.capture(), anyLong(), anyString(), any(), any());
        Set<String> names = new LinkedHashSet<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(readFile(path.getValue())))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                names.add(entry.getName());
            }
        }
        assertThat(names).contains("export.json", "propositions.xlsx", "argument-diagram.svg",
                "argument-diagram.png", "argument-diagram.jpg");
    }

    @Test
    void createWithoutFrozenSnapshotIsRejected() {
        when(exportMapper.countFreeze(DOC_ID)).thenReturn(0);
        BusinessException ex = catchThrowableOfType(() -> service.create(ADMIN, DOC_ID,
                new ExportCreateRequest(List.of("JSON"), null, null, true, null)), BusinessException.class);
        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.ADJUDICATION_STATUS_INVALID);
        assertThat(ex.getMessage()).contains("定稿冻结");
        verify(exportMapper, org.mockito.Mockito.never()).insertExport(any());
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
    }

    @Test
    void createRejectsGuideVersionDifferentFromFrozenSnapshot() {
        BusinessException ex = catchThrowableOfType(() -> service.create(ADMIN, DOC_ID,
                new ExportCreateRequest(List.of("JSON"), null, null, null, "GUIDE-OTHER")), BusinessException.class);
        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR);
        assertThat(ex.getMessage()).contains("指南版本与冻结版本不一致");
        verify(exportMapper, org.mockito.Mockito.never()).insertExport(any());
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
        when(assignmentService.requireActiveAssignment(3L, DOC_ID, 9L, "ADJUDICATOR"))
                .thenThrow(new BusinessException(ErrorCode.FORBIDDEN, "该用户在此文书上没有生效分配"));

        BusinessException ex = catchThrowableOfType(() -> service.create(ADJUDICATOR, DOC_ID,
                new ExportCreateRequest(List.of("JSON"), null, null, null, null)), BusinessException.class);
        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN);
        verify(exportMapper, org.mockito.Mockito.never()).insertExport(any());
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
        when(exportMapper.findById(42L)).thenReturn(row("DONE", "/tmp/x_导出.json"));
        ExportRecordVO done = service.get(ADMIN, 42L);
        assertThat(done.fileUrl()).isEqualTo("/api/v1/exports/42/file");
        assertThat(done.formats()).containsExactly("JSON");
        assertThat(done.sha256()).hasSize(64);

        when(exportMapper.findById(42L)).thenReturn(row("PENDING", null));
        assertThat(service.get(ADMIN, 42L).fileUrl()).isNull();
    }

    @Test
    void downloadIsRejectedUntilDone() {
        when(exportMapper.findById(42L)).thenReturn(row("PENDING", null));
        BusinessException ex = catchThrowableOfType(() -> service.download(ADMIN, 42L), BusinessException.class);
        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.ADJUDICATION_STATUS_INVALID);
    }

    @Test
    void missingExportReturnsNotFound() {
        when(exportMapper.findById(404L)).thenReturn(null);
        BusinessException ex = catchThrowableOfType(() -> service.get(ADMIN, 404L), BusinessException.class);
        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.NOT_FOUND);
    }

    // ------------------------------------------------------------------ fixtures

    private static DocumentRecord document() {
        DocumentRecord doc = new DocumentRecord();
        doc.setDocId(DOC_ID);
        doc.setTaskId(3L);
        doc.setCaseNo("（2026）京01民终1234号");
        doc.setDocVersion("v1");
        return doc;
    }

    private static FrozenSampleContent content() {
        List<FrozenProposition> props = new ArrayList<>();
        props.add(new FrozenProposition(1, 0, 6, "被告应当付款。", "SF"));
        props.add(new FrozenProposition(2, 6, 12, "原告主张成立。", "GF"));
        List<FrozenRelation> rels = new ArrayList<>();
        rels.add(new FrozenRelation(1, "S", "1", "2", "S(1,2)"));
        return new FrozenSampleContent(DOC_ID, "被告应当付款。原告主张成立。", "GUIDE-2026.1", props, rels);
    }

    private static ExportLogRow row(String status, String filePath) {
        return new ExportLogRow(42L, "DOCUMENT", 3L, DOC_ID, "JSON", "GUIDE-2026.1", "导出.json", filePath,
                123L, "a".repeat(64), status, null, 1L, null, null, LocalDateTime.now());
    }

    private static byte[] readFile(String path) {
        try {
            return Files.readAllBytes(Path.of(path));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
