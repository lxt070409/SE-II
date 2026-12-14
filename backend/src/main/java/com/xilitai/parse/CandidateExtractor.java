package com.xilitai.parse;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** 在裁判文书中定位“本院认为”后的说理候选范围。 */
public final class CandidateExtractor {

    private static final String MARKER_PRIMARY = "本院认为";
    private static final String[] MARKERS = {"本院经审理认为", "本院经审查认为", MARKER_PRIMARY};
    private static final double CONFIDENCE_PRIMARY = 0.98;
    private static final double CONFIDENCE_OTHER = 0.95;
    private static final double CONFIDENCE_FALLBACK = 0.60;

    private CandidateExtractor() {
    }

    public static ParsedDocument extract(String text) {
        String safe = text == null ? "" : text;
        int contentEnd = trimEnd(safe);
        List<ParseCandidate> candidates = findCandidates(safe, contentEnd);
        if (candidates.isEmpty()) {
            if (contentEnd == 0) {
                return new ParsedDocument(safe, null, null, null, List.of(), "未解析到可读文本");
            }
            ParseCandidate fallback = new ParseCandidate(0, contentEnd, CONFIDENCE_FALLBACK,
                    "未定位到「本院认为」，返回全文候选范围，请人工确认");
            return new ParsedDocument(safe, 0, contentEnd, CONFIDENCE_FALLBACK, List.of(fallback),
                    "未定位到「本院认为」，已返回全文候选范围");
        }
        ParseCandidate primary = candidates.get(0);
        return new ParsedDocument(safe, primary.charStart(), primary.charEnd(), primary.confidence(),
                candidates, null);
    }

    private static List<ParseCandidate> findCandidates(String text, int contentEnd) {
        List<ParseCandidate> found = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (String marker : MARKERS) {
            int from = 0;
            while (from < text.length()) {
                int index = text.indexOf(marker, from);
                if (index < 0) {
                    break;
                }
                if (index < contentEnd) {
                    String key = index + ":" + contentEnd;
                    if (seen.add(key)) {
                        found.add(new ParseCandidate(index, contentEnd,
                                MARKER_PRIMARY.equals(marker) ? CONFIDENCE_PRIMARY : CONFIDENCE_OTHER,
                                "定位到说理部分起点「" + marker + "」"));
                    }
                }
                from = index + marker.length();
            }
        }
        found.sort(Comparator.comparingInt(ParseCandidate::charStart)
                .thenComparing(Comparator.comparingDouble(ParseCandidate::confidence).reversed()));
        return found;
    }

    private static int trimEnd(String text) {
        int end = text.length();
        while (end > 0 && Character.isWhitespace(text.charAt(end - 1))) {
            end--;
        }
        return end;
    }
}