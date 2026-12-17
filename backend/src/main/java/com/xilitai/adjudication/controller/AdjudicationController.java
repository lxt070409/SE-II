package com.xilitai.adjudication.controller;

import com.xilitai.adjudication.dto.AdjudicationRequests;
import com.xilitai.adjudication.dto.FreezeRequest;
import com.xilitai.adjudication.service.AdjudicationService;
import com.xilitai.adjudication.service.ComparisonService;
import com.xilitai.adjudication.service.FreezeService;
import com.xilitai.adjudication.vo.AdjudicationRoundVO;
import com.xilitai.adjudication.vo.ComparisonVO;
import com.xilitai.adjudication.vo.FreezeVO;
import com.xilitai.adjudication.vo.PropositionFreezeVO;
import com.xilitai.common.security.AuthUserContext;
import com.xilitai.common.web.ApiResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 比对与裁定接口。
 *
 * <p>GET  /documents/{docId}/comparison   operationId: adjudication.compare
 * <p>POST /documents/{docId}/adjudications operationId: adjudication.decide
 * <p>POST /documents/{docId}/proposition-freeze operationId: adjudication.freezeProposition
 * <p>POST /documents/{docId}/freeze          operationId: adjudication.freeze
 */
@RestController
@Validated
@RequestMapping("/documents")
public class AdjudicationController {

    private final ComparisonService comparisonService;
    private final AdjudicationService adjudicationService;
    private final FreezeService freezeService;

    public AdjudicationController(ComparisonService comparisonService, AdjudicationService adjudicationService,
                                  FreezeService freezeService) {
        this.comparisonService = comparisonService;
        this.adjudicationService = adjudicationService;
        this.freezeService = freezeService;
    }

    @GetMapping("/{docId}/comparison")
    public ApiResponse<ComparisonVO> compare(AuthUserContext context,
                                             @PathVariable @Positive long docId,
                                             @RequestParam(required = false) @Min(1) Integer round,
                                             @RequestParam(defaultValue = "false") boolean includeUnchanged) {
        return ApiResponse.ok(comparisonService.compare(context, docId, round, includeUnchanged));
    }

    @PostMapping("/{docId}/adjudications")
    public ApiResponse<AdjudicationRoundVO> decide(AuthUserContext context,
                                                   @PathVariable @Positive long docId,
                                                   @Valid @RequestBody AdjudicationRequests.Decide request) {
        return ApiResponse.ok(adjudicationService.decide(context, docId, request));
    }

    @PostMapping("/{docId}/proposition-freeze")
    public ApiResponse<PropositionFreezeVO> freezePropositions(AuthUserContext context,
                                                                @PathVariable @Positive long docId) {
        return ApiResponse.ok(freezeService.freezePropositions(context, docId));
    }

    @PostMapping("/{docId}/freeze")
    public ApiResponse<FreezeVO> freeze(AuthUserContext context,
                                        @PathVariable @Positive long docId,
                                        @Valid @RequestBody(required = false) FreezeRequest request) {
        return ApiResponse.ok(freezeService.freeze(context, docId, request));
    }
}
