package com.xilitai.export.controller;

import com.xilitai.common.security.AuthUserContext;
import com.xilitai.common.web.ApiResponse;
import com.xilitai.common.web.PageVO;
import com.xilitai.export.service.QualityStatService;
import com.xilitai.export.vo.QualityReportVO;
import com.xilitai.export.vo.QualityStatsVO;
import jakarta.validation.constraints.Positive;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

/**
 * 标注质量统计接口（UC-18）。
 *
 * <p>GET /quality/stats                 operationId: quality.stats（每次调用增量计算并归档历史报表）
 * <p>GET /quality/reports               operationId: quality.listReports（历史统计报表列表）
 * <p>GET /quality/reports/{reportId}    operationId: quality.getReport（历史报表快照，只读）
 */
@RestController
@Validated
public class QualityStatsController {

    private final QualityStatService qualityStatService;

    public QualityStatsController(QualityStatService qualityStatService) {
        this.qualityStatService = qualityStatService;
    }

    @GetMapping("/quality/stats")
    public ApiResponse<QualityStatsVO> stats(AuthUserContext context,
                                             @RequestParam(required = false) @Positive Long taskId,
                                             @RequestParam(required = false)
                                             @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                             @RequestParam(required = false)
                                             @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                             @RequestParam(required = false, defaultValue = "TASK") String dimension,
                                             @RequestParam(required = false) @Positive Long annotatorId) {
        return ApiResponse.ok(qualityStatService.stats(context, taskId, from, to, dimension, annotatorId));
    }

    @GetMapping("/quality/reports")
    public ApiResponse<PageVO<QualityReportVO>> listReports(AuthUserContext context,
                                                            @RequestParam(required = false) @Positive Long taskId,
                                                            @RequestParam(required = false)
                                                            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                                            @RequestParam(required = false)
                                                            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                                            @RequestParam(required = false) String dimension,
                                                            @RequestParam(required = false) @Positive Long annotatorId,
                                                            @RequestParam(required = false) @Positive Integer page,
                                                            @RequestParam(required = false) @Positive Integer size) {
        return ApiResponse.ok(qualityStatService.listReports(context, taskId, from, to, dimension, annotatorId, page, size));
    }

    @GetMapping("/quality/reports/{reportId}")
    public ApiResponse<QualityStatsVO> getReport(AuthUserContext context,
                                                 @PathVariable @Positive long reportId) {
        return ApiResponse.ok(qualityStatService.getReport(context, reportId));
    }
}
