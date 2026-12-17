package com.xilitai.annotation.controller;

import com.xilitai.annotation.dto.AnnotationRequests.*;
import com.xilitai.annotation.dto.AnnotationResponses.*;
import com.xilitai.annotation.service.AnnotationSubmissionInvalid;
import com.xilitai.annotation.service.AnnotationSubmissionService;
import com.xilitai.annotation.service.AnnotationVersionConflict;
import com.xilitai.annotation.service.AnnotationWorkspaceService;
import com.xilitai.common.security.AuthUserContext;
import com.xilitai.common.web.ApiResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

/** 工作台和草稿读写从 JWT 取得标注员身份。 */
@RestController
@Validated
public class AnnotationController {
    private final AnnotationWorkspaceService workspace;
    private final AnnotationSubmissionService submissions;

    public AnnotationController(AnnotationWorkspaceService workspace, AnnotationSubmissionService submissions) {
        this.submissions = submissions;
        this.workspace = workspace;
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
