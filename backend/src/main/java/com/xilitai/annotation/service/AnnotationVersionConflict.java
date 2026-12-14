package com.xilitai.annotation.service;

import com.xilitai.common.web.BusinessException;
import com.xilitai.common.web.ErrorCode;
import java.time.OffsetDateTime;

public final class AnnotationVersionConflict extends BusinessException {
    public record Details(int currentVersion, long updatedBy, OffsetDateTime updatedAt) {}

    private final Details details;

    public AnnotationVersionConflict(Details details) {
        super(ErrorCode.ANNOTATION_VERSION_CONFLICT);
        this.details = details;
    }

    public Details details() {
        return details;
    }
}
