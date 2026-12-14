package com.xilitai.annotation.controller;

import com.xilitai.annotation.dto.AnnotationRequests.*;
import com.xilitai.annotation.service.AnnotationDraftValidator;
import com.xilitai.annotation.service.AnnotationVersionConflict;
import com.xilitai.common.web.ApiResponse;
import com.xilitai.common.web.BusinessException;
import com.xilitai.common.web.ErrorCode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

/** M1 路由与输入校验。待接入任务分配和认证后，实现 M2 的正式读写。 */
@RestController
@Validated
public class AnnotationController {
    @GetMapping("/tasks/{taskId}/documents/{docId}/workbench")
    public void getWorkbench(@PathVariable @Positive long taskId, @PathVariable @Positive long docId) {
        throw unavailable();
    }

    @GetMapping("/documents/{docId}/segments")
    public void listSegments(@PathVariable @Positive long docId) {
        throw unavailable();
    }

    @PutMapping("/documents/{docId}/segments")
    public void saveSegments(@PathVariable @Positive long docId, @Valid @RequestBody SaveSegments request) {
        AnnotationDraftValidator.validateSegments(request.segments());
        throw unavailable();
    }

    @GetMapping("/documents/{docId}/propositions")
    public void listPropositions(@PathVariable @Positive long docId) {
        throw unavailable();
    }

    @PutMapping("/documents/{docId}/propositions")
    public void savePropositions(@PathVariable @Positive long docId, @Valid @RequestBody SavePropositions request) {
        AnnotationDraftValidator.validatePropositions(request.propositions());
        throw unavailable();
    }

    @GetMapping("/documents/{docId}/relations")
    public void listRelations(@PathVariable @Positive long docId) {
        throw unavailable();
    }

    @PutMapping("/documents/{docId}/relations")
    public void saveRelations(@PathVariable @Positive long docId, @Valid @RequestBody SaveRelations request) {
        AnnotationDraftValidator.validateRelations(request.relations());
        throw unavailable();
    }

    @PostMapping("/documents/{docId}/submissions")
    public void submit(@PathVariable @Positive long docId, @Valid @RequestBody Submit request) {
        throw unavailable();
    }

    @PostMapping("/documents/{docId}/submissions/withdraw")
    public void withdraw(@PathVariable @Positive long docId, @Valid @RequestBody Withdraw request) {
        throw unavailable();
    }

    @GetMapping("/adjudication/queue")
    public void list(@RequestParam(defaultValue = "1") @Min(1) int page,
                     @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
                     @RequestParam(required = false) @Positive Long taskId,
                     @RequestParam(required = false) String cause) {
        throw unavailable();
    }

    @ExceptionHandler(AnnotationVersionConflict.class)
    public ResponseEntity<ApiResponse<AnnotationVersionConflict.Details>> handleConflict(AnnotationVersionConflict ex) {
        return ResponseEntity.status(ex.getErrorCode().getHttpStatus())
                .body(new ApiResponse<>(ex.getCode(), ex.getMessage(), ex.details()));
    }

    private static BusinessException unavailable() {
        return new BusinessException(ErrorCode.ANNOTATION_UNAVAILABLE);
    }
}
