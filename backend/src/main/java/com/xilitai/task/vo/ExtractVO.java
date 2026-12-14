package com.xilitai.task.vo;

import com.xilitai.parse.CandidateExtractor;
import com.xilitai.parse.ParseCandidate;
import com.xilitai.parse.ParsedDocument;
import com.xilitai.task.model.DocumentRecord;

import java.util.List;

public record ExtractVO(
        Long docId,
        Integer charStart,
        Integer charEnd,
        String textPreview,
        Double confidence,
        String extractStatus,
        String text,
        String textFingerprint,
        String extractMessage,
        List<CandidateVO> candidates) {

    public static ExtractVO from(DocumentRecord doc) {
        ParsedDocument parsed = CandidateExtractor.extract(doc.getTextSnapshot());
        List<CandidateVO> candidates = parsed.candidates().stream()
                .map(c -> new CandidateVO(c.charStart(), c.charEnd(), c.confidence(), c.reason()))
                .toList();
        String text = doc.getTextSnapshot() == null ? "" : doc.getTextSnapshot();
        String preview = text.length() <= 200 ? text : text.substring(0, 200);
        return new ExtractVO(doc.getDocId(), doc.getCharStart(), doc.getCharEnd(), preview,
                doc.getExtractConfidence() == null ? null : doc.getExtractConfidence().doubleValue(),
                doc.getExtractStatus(), text, doc.getTextFingerprint(), doc.getExtractMessage(), candidates);
    }

    public record CandidateVO(int charStart, int charEnd, double confidence, String reason) {
    }
}