package com.xilitai.export;

import com.xilitai.common.security.AuthUserArgumentResolver;
import com.xilitai.common.security.AuthUserContext;
import com.xilitai.common.web.BusinessException;
import com.xilitai.common.web.ErrorCode;
import com.xilitai.common.web.GlobalExceptionHandler;
import com.xilitai.common.web.PageVO;
import com.xilitai.export.controller.ExportController;
import com.xilitai.export.controller.QualityStatsController;
import com.xilitai.export.dto.ExportBatchRequest;
import com.xilitai.export.service.ExportService;
import com.xilitai.export.service.QualityStatService;
import com.xilitai.export.vo.ExportPartVO;
import com.xilitai.export.vo.ExportRecordVO;
import com.xilitai.export.vo.ExportScopeSummaryVO;
import com.xilitai.export.vo.ExportTaskVO;
import com.xilitai.export.vo.QualityReportVO;
import com.xilitai.export.vo.QualityStatsVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 导出与质量统计接口的请求解析、响应包装与下载响应头（UC-17 / UC-18）。
 *
 * <p>对应 operationId：export.create / export.createBatch / export.scopeSummary / export.get /
 * export.download / export.downloadPart / quality.stats / quality.listReports / quality.getReport。</p>
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("导出与质量统计控制器")
class ExportControllerTest {

    private static final String AUTH_ATTR = "com.xilitai.common.security.AuthUserArgumentResolver.AUTH";
    private static final AuthUserContext ADMIN = new AuthUserContext(1L, List.of("ADMIN"), "ADMIN");

    @Mock
    private ExportService exportService;
    @Mock
    private QualityStatService qualityStatService;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(
                        new ExportController(exportService), new QualityStatsController(qualityStatService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .setCustomArgumentResolvers(new AuthUserArgumentResolver())
                .build();
    }

    private MockHttpServletRequestBuilder authed(MockHttpServletRequestBuilder builder) {
        return builder.header("Authorization", "Bearer test").requestAttr(AUTH_ATTR, ADMIN);
    }

    private static ExportTaskVO task(String status) {
        return new ExportTaskVO(11L, 1L, null, "DOCUMENT", status, List.of("JSON"),
                "T1_案号_v1_20261230T1800.json", LocalDateTime.of(2026, 12, 30, 18, 0));
    }

    private static QualityStatsVO stats() {
        return new QualityStatsVO("TASK", 3L, null, null, null, LocalDateTime.of(2026, 12, 30, 18, 0),
                List.of(), 2, 1, 99L, 5);
    }

    @Test
    @DisplayName("export.create 返回统一响应包装")
    void createReturnsTask() throws Exception {
        when(exportService.create(any(), eq(1L), any())).thenReturn(task("DONE"));

        mvc.perform(authed(post("/documents/1/exports"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"formats\":[\"JSON\"],\"scope\":\"DOCUMENT\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.exportId").value(11))
                .andExpect(jsonPath("$.data.scope").value("DOCUMENT"))
                .andExpect(jsonPath("$.data.status").value("DONE"));
    }

    @Test
    @DisplayName("export.create 请求体校验：formats 为空或格式非法返回 400/9002")
    void createValidatesFormats() throws Exception {
        mvc.perform(authed(post("/documents/1/exports"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"formats\":[]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(9002));

        mvc.perform(authed(post("/documents/1/exports"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"formats\":[\"PDF\"]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(9002));
    }

    @Test
    @DisplayName("export.create 业务异常映射为对应状态码")
    void createMapsBusinessException() throws Exception {
        when(exportService.create(any(), eq(1L), any()))
                .thenThrow(new BusinessException(ErrorCode.ADJUDICATION_STATUS_INVALID, "文书尚未冻结"));

        mvc.perform(authed(post("/documents/1/exports"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"formats\":[\"JSON\"]}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(4002));
    }

    @Test
    @DisplayName("export.createBatch 透传筛选条件与 scope")
    void createBatchPassesFilters() throws Exception {
        when(exportService.createBatch(any(), any())).thenReturn(task("PENDING"));

        mvc.perform(authed(post("/exports/batch"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"formats":["XLSX"],"scope":"STAT","taskId":3,"from":"2026-12-01",
                                 "to":"2026-12-31","dimension":"DOC","annotatorId":5,"reportId":99}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.status").value("PENDING"));

        ArgumentCaptor<ExportBatchRequest> captor = ArgumentCaptor.forClass(ExportBatchRequest.class);
        verify(exportService).createBatch(any(), captor.capture());
        ExportBatchRequest sent = captor.getValue();
        assertThat(sent.scope()).isEqualTo("STAT");
        assertThat(sent.formats()).containsExactly("XLSX");
        assertThat(sent.taskId()).isEqualTo(3L);
        assertThat(sent.from()).isEqualTo(LocalDate.of(2026, 12, 1));
        assertThat(sent.to()).isEqualTo(LocalDate.of(2026, 12, 31));
        assertThat(sent.dimension()).isEqualTo("DOC");
        assertThat(sent.annotatorId()).isEqualTo(5L);
        assertThat(sent.reportId()).isEqualTo(99L);
    }

    @Test
    @DisplayName("export.createBatch 非法 scope 返回 400/9002")
    void createBatchValidatesScope() throws Exception {
        mvc.perform(authed(post("/exports/batch"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"formats\":[\"ZIP\"],\"scope\":\"DOCUMENT\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(9002));
    }

    @Test
    @DisplayName("export.scopeSummary 透传 docId、taskId 与日期")
    void scopeSummaryPassesQuery() throws Exception {
        when(exportService.scopeSummary(any(), eq(1L), eq(3L),
                eq(LocalDate.of(2026, 12, 1)), eq(LocalDate.of(2026, 12, 31))))
                .thenReturn(new ExportScopeSummaryVO(3L, 1L, 2, 6, 4, 10, "v1.2"));

        mvc.perform(authed(get("/exports/scope-summary"))
                        .param("docId", "1").param("taskId", "3")
                        .param("from", "2026-12-01").param("to", "2026-12-31"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.docCount").value(2))
                .andExpect(jsonPath("$.data.totalCount").value(10))
                .andExpect(jsonPath("$.data.guideVersion").value("v1.2"));
    }

    @Test
    @DisplayName("export.get 返回导出记录与分片列表")
    void getReturnsRecordWithParts() throws Exception {
        ExportRecordVO record = new ExportRecordVO(11L, 1L, 3L, "TASK", "DONE", List.of("ZIP"),
                "批次.zip", "/exports/11/file", 2048L, "abc", null,
                LocalDateTime.of(2026, 12, 30, 18, 1), null,
                List.of(new ExportPartVO(1, "批次_1.zip", 1024L, "p1", "/exports/11/parts/1")));
        when(exportService.get(any(), eq(11L))).thenReturn(record);

        mvc.perform(authed(get("/exports/11")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.status").value("DONE"))
                .andExpect(jsonPath("$.data.sha256").value("abc"))
                .andExpect(jsonPath("$.data.parts[0].partNo").value(1))
                .andExpect(jsonPath("$.data.parts[0].fileUrl").value("/exports/11/parts/1"));
    }

    @Test
    @DisplayName("export.download 返回附件头与原始字节")
    void downloadSetsAttachmentHeaders() throws Exception {
        byte[] body = "{\"docId\":1}".getBytes(StandardCharsets.UTF_8);
        when(exportService.download(any(), eq(11L)))
                .thenReturn(new ExportService.Download("导出 结果.json", body));

        mvc.perform(authed(get("/exports/11/file")))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "application/octet-stream"))
                .andExpect(header().string("Content-Disposition",
                        "attachment; filename*=UTF-8''%E5%AF%BC%E5%87%BA%20%E7%BB%93%E6%9E%9C.json"))
                .andExpect(header().longValue("Content-Length", body.length))
                .andExpect(result -> assertThat(result.getResponse().getContentAsByteArray()).isEqualTo(body));
    }

    @Test
    @DisplayName("export.downloadPart 返回第 N 个分片")
    void downloadPartSetsAttachmentHeaders() throws Exception {
        byte[] body = new byte[]{1, 2, 3, 4, 5};
        when(exportService.downloadPart(any(), eq(11L), eq(2)))
                .thenReturn(new ExportService.Download("part-02.zip", body));

        mvc.perform(authed(get("/exports/11/parts/2")))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "application/octet-stream"))
                .andExpect(header().string("Content-Disposition",
                        "attachment; filename*=UTF-8''part-02.zip"))
                .andExpect(result -> assertThat(result.getResponse().getContentAsByteArray()).isEqualTo(body));
        verify(exportService).downloadPart(any(), eq(11L), eq(2));
    }

    @Test
    @DisplayName("下载未就绪映射为 409/4002")
    void downloadMapsNotReady() throws Exception {
        when(exportService.download(any(), eq(11L)))
                .thenThrow(new BusinessException(ErrorCode.ADJUDICATION_STATUS_INVALID, "导出尚未完成"));

        mvc.perform(authed(get("/exports/11/file")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(4002));
    }

    @Test
    @DisplayName("quality.stats 缺省 dimension 传 TASK，并透传其它筛选")
    void qualityStatsDefaultsToTask() throws Exception {
        when(qualityStatService.stats(any(), isNull(), isNull(), isNull(), eq("TASK"), isNull()))
                .thenReturn(stats());

        mvc.perform(authed(get("/quality/stats")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.dimension").value("TASK"))
                .andExpect(jsonPath("$.data.reportId").value(99));
        verify(qualityStatService).stats(any(), isNull(), isNull(), isNull(), eq("TASK"), isNull());
    }

    @Test
    @DisplayName("quality.stats 透传 taskId、日期、dimension 与 annotatorId")
    void qualityStatsPassesFilters() throws Exception {
        when(qualityStatService.stats(any(), eq(3L), eq(LocalDate.of(2026, 12, 1)),
                eq(LocalDate.of(2026, 12, 31)), eq("ANNOTATOR"), eq(5L))).thenReturn(stats());

        mvc.perform(authed(get("/quality/stats"))
                        .param("taskId", "3").param("from", "2026-12-01").param("to", "2026-12-31")
                        .param("dimension", "ANNOTATOR").param("annotatorId", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.frozenDocCount").value(2));
        verify(qualityStatService).stats(any(), eq(3L), eq(LocalDate.of(2026, 12, 1)),
                eq(LocalDate.of(2026, 12, 31)), eq("ANNOTATOR"), eq(5L));
    }

    @Test
    @DisplayName("quality.stats 业务异常（非法 dimension）映射为 400/9002")
    void qualityStatsMapsValidationError() throws Exception {
        when(qualityStatService.stats(any(), isNull(), isNull(), isNull(), eq("BAD"), isNull()))
                .thenThrow(new BusinessException(ErrorCode.VALIDATION_ERROR, "dimension 只能为 DOC、TASK 或 ANNOTATOR"));

        mvc.perform(authed(get("/quality/stats")).param("dimension", "BAD"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(9002));
    }

    @Test
    @DisplayName("quality.listReports 返回分页包装")
    void listReportsReturnsPage() throws Exception {
        PageVO<QualityReportVO> page = new PageVO<>(List.of(
                new QualityReportVO(99L, "TASK", 3L, null, null, null,
                        LocalDateTime.of(2026, 12, 30, 18, 0), 2, 1, 1L)), 1, 1, 20);
        when(qualityStatService.listReports(any(), eq(3L), isNull(), isNull(), eq("TASK"), isNull(), eq(1), eq(20)))
                .thenReturn(page);

        mvc.perform(authed(get("/quality/reports")).param("taskId", "3").param("dimension", "TASK")
                        .param("page", "1").param("size", "20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.items[0].reportId").value(99));
    }

    @Test
    @DisplayName("quality.getReport 返回历史报表快照")
    void getReportReturnsSnapshot() throws Exception {
        when(qualityStatService.getReport(any(), eq(99L))).thenReturn(stats());

        mvc.perform(authed(get("/quality/reports/99")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.reportId").value(99))
                .andExpect(jsonPath("$.data.comparableThreshold").value(5));
    }

    @Test
    @DisplayName("quality.getReport 报表不存在映射为 404/9003")
    void getReportNotFound() throws Exception {
        when(qualityStatService.getReport(any(), anyLong()))
                .thenThrow(new BusinessException(ErrorCode.NOT_FOUND, "统计报表不存在"));

        mvc.perform(authed(get("/quality/reports/12345")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(9003));
    }
}
