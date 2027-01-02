package com.xilitai.teach;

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

    public SampleController(SampleService sampleService, SecurityService securityService) {
        this.sampleService = sampleService;
        this.securityService = securityService;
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
