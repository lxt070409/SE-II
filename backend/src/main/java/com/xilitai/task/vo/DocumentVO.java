package com.xilitai.task.vo;

import com.xilitai.task.model.DocumentRecord;

import java.time.LocalDateTime;

public record DocumentVO(
        Long docId,
        Long taskId,
        String caseNo,
        String cause,
        String court,
        String docVersion,
        String sourceFormat,
        String rawFileName,
        String extractStatus,
        Integer charStart,
        Integer charEnd,
        Double extractConfidence,
        String extractMessage,
        boolean frozen,
        LocalDateTime frozenAt,
        LocalDateTime createdAt) {

    public static DocumentVO from(DocumentRecord doc) {
        return new DocumentVO(doc.getDocId(), doc.getTaskId(), doc.getCaseNo(), doc.getCause(),
                doc.getCourt(), doc.getDocVersion(), doc.getSourceFormat(), doc.getRawFileName(),
                doc.getExtractStatus(), doc.getCharStart(), doc.getCharEnd(),
                doc.getExtractConfidence() == null ? null : doc.getExtractConfidence().doubleValue(),
                doc.getExtractMessage(), Boolean.TRUE.equals(doc.getFrozen()), doc.getFrozenAt(),
                doc.getCreatedAt());
    }
}
