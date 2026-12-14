package com.xilitai.parse;

import java.util.List;

/** 解析结果：text 为全文，charStart/charEnd 为候选范围（0 基、左闭右开）。 */
public record ParsedDocument(
        String text,
        Integer charStart,
        Integer charEnd,
        Double confidence,
        List<ParseCandidate> candidates,
        String message) {

    public ParsedDocument {
        text = text == null ? "" : text;
        candidates = candidates == null ? List.of() : List.copyOf(candidates);
    }

    public boolean failed() {
        return text.isBlank();
    }
}