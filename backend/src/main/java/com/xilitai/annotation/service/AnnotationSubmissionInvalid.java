package com.xilitai.annotation.service;

import com.xilitai.annotation.dto.AnnotationResponses.Issue;
import com.xilitai.annotation.dto.AnnotationResponses.Issues;
import com.xilitai.common.web.BusinessException;
import com.xilitai.common.web.ErrorCode;
import java.util.List;

public final class AnnotationSubmissionInvalid extends BusinessException {
    private final Issues details;

    public AnnotationSubmissionInvalid(List<Issue> issues) {
        super(ErrorCode.ANNOTATION_SUBMISSION_INVALID);
        this.details = new Issues(List.copyOf(issues));
    }

    public Issues details() { return details; }
}
