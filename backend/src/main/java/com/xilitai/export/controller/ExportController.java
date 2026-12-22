package com.xilitai.export.controller;

import com.xilitai.common.security.AuthUserContext;
import com.xilitai.common.web.ApiResponse;
import com.xilitai.export.dto.ExportBatchRequest;
import com.xilitai.export.dto.ExportCreateRequest;
import com.xilitai.export.service.ExportService;
import com.xilitai.export.vo.ExportRecordVO;
import com.xilitai.export.vo.ExportScopeSummaryVO;
import com.xilitai.export.vo.ExportTaskVO;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;

/**
 * 导出成果接口（UC-17）。
 *
 * <p>POST /documents/{docId}/exports           operationId: export.create
 * <p>POST /exports/batch                       operationId: export.createBatch
 * <p>GET  /exports/scope-summary               operationId: export.scopeSummary
 * <p>GET  /exports/{exportId}                  operationId: export.get
 * <p>GET  /exports/{exportId}/file             operationId: export.download
 * <p>GET  /exports/{exportId}/parts/{partNo}    operationId: export.downloadPart
 */
@RestController
@Validated
public class ExportController {

    private final ExportService exportService;

    public ExportController(ExportService exportService) {
        this.exportService = exportService;
    }

    @PostMapping("/documents/{docId}/exports")
    public ApiResponse<ExportTaskVO> create(AuthUserContext context,
                                            @PathVariable @Positive long docId,
                                            @Valid @RequestBody ExportCreateRequest request) {
        return ApiResponse.ok(exportService.create(context, docId, request));
    }

    @PostMapping("/exports/batch")
    public ApiResponse<ExportTaskVO> createBatch(AuthUserContext context,
                                                 @Valid @RequestBody ExportBatchRequest request) {
        return ApiResponse.ok(exportService.createBatch(context, request));
    }

    @GetMapping("/exports/scope-summary")
    public ApiResponse<ExportScopeSummaryVO> scopeSummary(AuthUserContext context,
                                                          @RequestParam(required = false) @Positive Long docId,
                                                          @RequestParam(required = false) @Positive Long taskId,
                                                          @RequestParam(required = false)
                                                          @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                                          @RequestParam(required = false)
                                                          @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return ApiResponse.ok(exportService.scopeSummary(context, docId, taskId, from, to));
    }

    @GetMapping("/exports/{exportId}")
    public ApiResponse<ExportRecordVO> get(AuthUserContext context,
                                           @PathVariable @Positive long exportId) {
        return ApiResponse.ok(exportService.get(context, exportId));
    }

    @GetMapping("/exports/{exportId}/file")
    public ResponseEntity<byte[]> download(AuthUserContext context,
                                           @PathVariable @Positive long exportId) {
        return toDownloadResponse(exportService.download(context, exportId));
    }

    @GetMapping("/exports/{exportId}/parts/{partNo}")
    public ResponseEntity<byte[]> downloadPart(AuthUserContext context,
                                               @PathVariable @Positive long exportId,
                                               @PathVariable @Positive int partNo) {
        return toDownloadResponse(exportService.downloadPart(context, exportId, partNo));
    }

    private static ResponseEntity<byte[]> toDownloadResponse(ExportService.Download download) {
        String encoded = URLEncoder.encode(download.fileName(), StandardCharsets.UTF_8).replace("+", "%20");
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_OCTET_STREAM);
        headers.set(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + encoded);
        headers.setContentLength(download.bytes().length);
        return ResponseEntity.ok().headers(headers).body(download.bytes());
    }
}
