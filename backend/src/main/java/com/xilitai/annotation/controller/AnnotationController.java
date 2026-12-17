package com.xilitai.annotation.controller;

import com.xilitai.annotation.dto.AnnotationRequests.*;
import com.xilitai.annotation.dto.AnnotationResponses.*;
import com.xilitai.annotation.service.AnnotationSubmissionInvalid;
import com.xilitai.annotation.service.AnnotationSubmissionService;
import com.xilitai.annotation.service.AnnotationVersionConflict;
import com.xilitai.annotation.service.AnnotationRoundService;
import com.xilitai.annotation.service.AnnotationWorkspaceService;
import com.xilitai.common.security.AuthUserContext;
import com.xilitai.common.web.ApiResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import java.math.BigDecimal;

/** 工作台和草稿读写从 JWT 取得标注员身份；统一切分确认仅责任裁定者可调用。 */
@RestController
@Validated
public class AnnotationController {
    private final AnnotationWorkspaceService workspace;
    private final AnnotationSubmissionService submissions;
    private final AnnotationRoundService rounds;

    public AnnotationController(AnnotationWorkspaceService workspace, AnnotationSubmissionService submissions,
                                AnnotationRoundService rounds) {
        this.submissions = submissions;
        this.workspace = workspace;
        this.rounds = rounds;
    }

    @GetMapping("/tasks/{taskId}/documents/{docId}/workbench")
    public ApiResponse<Workbench> getWorkbench(@PathVariable @Positive long taskId,
                                                @PathVariable @Positive long docId, AuthUserContext user) {
        return ApiResponse.ok(workspace.workbench(user, taskId, docId));
    }

    @GetMapping("/documents/{docId}/segments")
    public ApiResponse<Segments> listSegments(@PathVariable @Positive long docId, AuthUserContext user) {
        return ApiResponse.ok(workspace.listSegments(user, docId));
    }

    @PutMapping("/documents/{docId}/segments")
    public ApiResponse<Segments> saveSegments(@PathVariable @Positive long docId,
            @Valid @RequestBody SaveSegments request, AuthUserContext user) {
        return ApiResponse.ok(workspace.saveSegments(user, docId, request));
    }

    @GetMapping("/documents/{docId}/propositions")
    public ApiResponse<Propositions> listPropositions(@PathVariable @Positive long docId, AuthUserContext user) {
        return ApiResponse.ok(workspace.listPropositions(user, docId));
    }

    @PutMapping("/documents/{docId}/propositions")
    public ApiResponse<Propositions> savePropositions(@PathVariable @Positive long docId,
            @Valid @RequestBody SavePropositions request, AuthUserContext user) {
        return ApiResponse.ok(workspace.savePropositions(user, docId, request));
    }

    @GetMapping("/documents/{docId}/relations")
    public ApiResponse<Relations> listRelations(@PathVariable @Positive long docId, AuthUserContext user) {
        return ApiResponse.ok(workspace.listRelations(user, docId));
    }

    @PutMapping("/documents/{docId}/relations")
    public ApiResponse<Relations> saveRelations(@PathVariable @Positive long docId,
            @Valid @RequestBody SaveRelations request, AuthUserContext user) {
        return ApiResponse.ok(workspace.saveRelations(user, docId, request));
    }

    @PostMapping("/documents/{docId}/submissions")
    public ApiResponse<SubmissionResult> submit(@PathVariable @Positive long docId,
            @Valid @RequestBody Submit request, AuthUserContext user) {
        return ApiResponse.ok(submissions.submit(user, docId, request));
    }

    @PostMapping("/documents/{docId}/submissions/withdraw")
    public ApiResponse<SubmissionResult> withdraw(@PathVariable @Positive long docId,
            @Valid @RequestBody Withdraw request, AuthUserContext user) {
        return ApiResponse.ok(submissions.withdraw(user, docId, request));
    }

    @GetMapping("/adjudication/queue")
    public ApiResponse<QueuePage> list(@RequestParam(defaultValue = "1") @Min(1) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            @RequestParam(required = false) @Positive Long taskId, @RequestParam(required = false) String cause,
            AuthUserContext user) {
        return ApiResponse.ok(submissions.queue(user, page, size, taskId, cause));
    }

    /** 责任裁定者读取各标注员切分候选；一致率仅供参考，不自动选取。 */
    /** 当前裁定责任人负责的在办文书清单（含尚未提交命题的文书），用于进入统一切分确认。 */
    @GetMapping("/documents/review")
    public ApiResponse<ReviewDocuments> listReviewDocuments(@RequestParam(required = false) Long taskId,
                                                            @RequestParam(required = false) String cause,
                                                            AuthUserContext user) {
        return ApiResponse.ok(new ReviewDocuments(rounds.reviewDocuments(user, taskId, cause)));
    }

    @GetMapping("/documents/{docId}/segmentation-candidates")
    public ApiResponse<SegmentationCandidates> listSegmentationCandidates(@PathVariable @Positive long docId,
                                                                          AuthUserContext user) {
        var cuts = rounds.candidates(user, docId);
        BigDecimal consistency = cuts.size() == 2
                ? AnnotationRoundService.agreement(cuts.get(0).segments(), cuts.get(1).segments()) : null;
        return ApiResponse.ok(new SegmentationCandidates(docId, consistency, cuts.stream()
                .map(c -> new SegmentationCandidate(c.annotatorId(), c.version(), c.segments())).toList()));
    }

    /** 责任裁定者确认统一切分；候选版本必须与当前草稿一致。 */
    @PostMapping("/documents/{docId}/segmentation")
    public ApiResponse<PublishedSegmentation> publishSegmentation(@PathVariable @Positive long docId,
            @Valid @RequestBody PublishSegmentation request, AuthUserContext user) {
        long versionId = rounds.publish(user, docId, request.expectedVersions(), request.segments());
        return ApiResponse.ok(new PublishedSegmentation(docId, versionId));
    }

    @ExceptionHandler(AnnotationSubmissionInvalid.class)
    public ResponseEntity<ApiResponse<Issues>> handleInvalid(AnnotationSubmissionInvalid ex) {
        return ResponseEntity.badRequest().body(new ApiResponse<>(ex.getCode(), ex.getMessage(), ex.details()));
    }

    @ExceptionHandler(AnnotationVersionConflict.class)
    public static ResponseEntity<ApiResponse<AnnotationVersionConflict.Details>> handleConflict(AnnotationVersionConflict ex) {
        return ResponseEntity.status(ex.getErrorCode().getHttpStatus())
                .body(new ApiResponse<>(ex.getCode(), ex.getMessage(), ex.details()));
    }
}
