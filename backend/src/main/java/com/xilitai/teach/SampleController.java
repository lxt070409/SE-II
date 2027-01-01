package com.xilitai.teach;

import com.xilitai.adjudication.service.FrozenSnapshotQueryService;
import com.xilitai.common.security.AuthUserContext;
import com.xilitai.common.security.SecurityService;
import com.xilitai.common.web.ApiResponse;
import com.xilitai.common.web.PageVO;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 教学样例接口（D 域，UC-19 制作标准答案）。
 *
 * <p>教师制作/查看/固化教学样例；固化后样例版本可被 UC-20 发布为练习。</p>
 */
@RestController
@RequestMapping("/teach")
public class SampleController {

    private final SampleService sampleService;
    private final SecurityService securityService;
    private final FrozenSnapshotQueryService frozenSnapshotQueryService;

    public SampleController(SampleService sampleService, SecurityService securityService,
                            FrozenSnapshotQueryService frozenSnapshotQueryService) {
        this.sampleService = sampleService;
        this.securityService = securityService;
        this.frozenSnapshotQueryService = frozenSnapshotQueryService;
    }

    /** 样例列表（operationId: teach.listSamples）。 */
    @GetMapping("/samples")
    public ApiResponse<PageVO<SampleVO.SampleSummary>> list(
            AuthUserContext context,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        securityService.requireRole(context, "TEACHER");
        long total = sampleService.countSamples(context.userId());
        var items = sampleService.listSamples(context.userId(), page, size);
        return ApiResponse.ok(new PageVO<>(items, total, page, size));
    }

    /** 新建样例（operationId: teach.createSample）。 */
    @PostMapping("/samples")
    public ApiResponse<Long> create(
            AuthUserContext context,
            @Valid @RequestBody SampleRequest.CreateSample request) {
        securityService.requireRole(context, "TEACHER");
        long sampleId = sampleService.createSample(context.userId(), request);
        return ApiResponse.ok(sampleId);
    }

    /** 从已冻结科研文书派生标准答案草稿（operationId: teach.createSampleFromFreeze）。 */
    @PostMapping("/samples/from-freeze")
    public ApiResponse<Long> createFromFreeze(
            AuthUserContext context,
            @Valid @RequestBody SampleRequest.FromFreeze request) {
        securityService.requireRole(context, "TEACHER");
        return ApiResponse.ok(sampleService.createSampleFromFreeze(context.userId(), request));
    }

    /** 列出可派生标准答案的已冻结科研文书（operationId: teach.listFrozenDocuments）。 */
    @GetMapping("/frozen-documents")
    public ApiResponse<List<FrozenDocumentVO.Summary>> listFrozenDocuments(AuthUserContext context) {
        securityService.requireRole(context, "TEACHER");
        return ApiResponse.ok(frozenSnapshotQueryService.listDocuments().stream()
                .map(s -> new FrozenDocumentVO.Summary(s.docId(), s.caseNo(), s.cause(), s.court(),
                        s.guideVersion(), s.frozenAt()))
                .toList());
    }

    /** 预览已冻结科研文书的命题与关系（operationId: teach.getFrozenDocument）。 */
    @GetMapping("/frozen-documents/{docId}")
    public ApiResponse<FrozenDocumentVO.Detail> getFrozenDocument(
            AuthUserContext context,
            @PathVariable long docId) {
        securityService.requireRole(context, "TEACHER");
        FrozenSnapshotQueryService.FrozenDocumentSummary summary = frozenSnapshotQueryService.findSummary(docId);
        FrozenSnapshotQueryService.FrozenSampleContent content = frozenSnapshotQueryService.load(docId);
        List<FrozenDocumentVO.ItemVO> propositions = content.propositions().stream()
                .map(p -> new FrozenDocumentVO.ItemVO(p.seqNo(), p.charStart(), p.charEnd(), p.text(),
                        p.labelCode(), null, null, null, null))
                .toList();
        List<FrozenDocumentVO.ItemVO> relations = content.relations().stream()
                .map(r -> new FrozenDocumentVO.ItemVO(r.seqNo(), null, null, null, null,
                        r.relType(), r.fromRef(), r.toRef(), r.formalExpr()))
                .toList();
        return ApiResponse.ok(new FrozenDocumentVO.Detail(docId, summary.caseNo(), summary.cause(),
                summary.court(), summary.guideVersion(), content.textSnapshot(), propositions, relations));
    }

    /** 样例详情。 */
    @GetMapping("/samples/{sampleId}")
    public ApiResponse<SampleVO.SampleDetail> detail(
            AuthUserContext context,
            @PathVariable long sampleId) {
        securityService.requireRole(context, "TEACHER");
        return ApiResponse.ok(sampleService.getSample(sampleId, context.userId()));
    }

    /** 固化样例版本（置只读）。 */
    @PostMapping("/samples/{sampleId}/freeze")
    public ApiResponse<Void> freeze(
            AuthUserContext context,
            @PathVariable long sampleId,
            @Valid @RequestBody SampleRequest.FreezeRequest request) {
        securityService.requireRole(context, "TEACHER");
        sampleService.freezeSample(sampleId, context.userId(), request.guideVersion());
        return ApiResponse.ok();
    }
}
