package com.xilitai.teach;

import com.xilitai.adjudication.service.FrozenSnapshotQueryService;
import com.xilitai.common.security.AuthUserContext;
import com.xilitai.common.security.SecurityService;
import com.xilitai.common.web.ApiResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 冻结科研文书查询接口（D 域，UC-19 定稿复制来源）。
 *
 * <p>对齐 openapi 契约 {@code /teach/frozen-documents}：教师查询可派生标准答案的
 * 已冻结科研文书列表、预览其命题与关系。原实现误挂在 {@code /teach/samples} 前缀下
 * （见缺陷 DEF-001），此处独立成 Controller 修正路径。</p>
 */
@RestController
@RequestMapping("/teach/frozen-documents")
public class FrozenDocumentController {

    private final SecurityService securityService;
    private final FrozenSnapshotQueryService frozenSnapshotQueryService;

    public FrozenDocumentController(SecurityService securityService,
                                    FrozenSnapshotQueryService frozenSnapshotQueryService) {
        this.securityService = securityService;
        this.frozenSnapshotQueryService = frozenSnapshotQueryService;
    }

    /** 列出可派生标准答案的已冻结科研文书（operationId: teach.listFrozenDocuments）。 */
    @GetMapping
    public ApiResponse<List<FrozenDocumentVO.Summary>> listFrozenDocuments(AuthUserContext context) {
        securityService.requireRole(context, "TEACHER");
        return ApiResponse.ok(frozenSnapshotQueryService.listDocuments().stream()
                .map(s -> new FrozenDocumentVO.Summary(s.docId(), s.caseNo(), s.cause(), s.court(),
                        s.guideVersion(), s.frozenAt()))
                .toList());
    }

    /** 预览已冻结科研文书的命题与关系（operationId: teach.getFrozenDocument）。 */
    @GetMapping("/{docId}")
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
}
