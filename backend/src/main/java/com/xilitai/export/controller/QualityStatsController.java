package com.xilitai.export.controller;

import com.xilitai.common.security.AuthUserContext;
import com.xilitai.common.web.ApiResponse;
import com.xilitai.export.service.QualityStatService;
import com.xilitai.export.vo.QualityStatsVO;
import jakarta.validation.constraints.Positive;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

/**
 * 标注质量统计接口（UC-18）。operationId: quality.stats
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
                                             @RequestParam(required = false, defaultValue = "TASK") String dimension) {
        return ApiResponse.ok(qualityStatService.stats(context, taskId, from, to, dimension));
    }
}
