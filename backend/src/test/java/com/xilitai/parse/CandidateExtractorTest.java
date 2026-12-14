package com.xilitai.parse;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CandidateExtractorTest {

    @Test
    void locatesPrimaryMarkerAndReturnsReasoningRange() {
        String text = "原告诉称……\n本院经审理认为，本案争议焦点如下。\n本院认为，合同有效。";

        ParsedDocument doc = CandidateExtractor.extract(text);

        assertFalse(doc.failed());
        assertEquals(text.length(), doc.charEnd());
        assertEquals(0.95, doc.confidence());
        assertEquals(text.indexOf("本院经审理认为"), doc.charStart());
        assertEquals(2, doc.candidates().size());
    }

    @Test
    void prefersPrimaryMarkerWhenSameStart() {
        String text = "abc本院认为应当支持。";
        ParsedDocument doc = CandidateExtractor.extract(text);
        assertEquals(3, doc.charStart());
        assertEquals(0.98, doc.confidence());
    }

    @Test
    void fallsBackToFullTextCandidateWhenNoMarker() {
        String text = "原告与被告买卖合同纠纷一案。  ";

        ParsedDocument doc = CandidateExtractor.extract(text);

        assertEquals(0, doc.charStart());
        assertEquals(text.stripTrailing().length(), doc.charEnd());
        assertEquals(0.60, doc.confidence());
        assertEquals(1, doc.candidates().size());
        assertTrue(doc.message() != null && doc.message().contains("未定位"));
    }

    @Test
    void emptyTextIsFailed() {
        ParsedDocument doc = CandidateExtractor.extract("   \n");
        assertTrue(doc.failed());
        assertNull(doc.charStart());
        assertTrue(doc.candidates().isEmpty());
    }

    @Test
    void parserFactoryDetectsSupportedExtensions() {
        assertEquals(SourceFormat.DOCX, ParserFactory.detectFormat("judgment.DOCX"));
        assertEquals(SourceFormat.PDF, ParserFactory.detectFormat("a.pdf"));
        assertEquals(SourceFormat.TXT, ParserFactory.detectFormat("a.txt"));
        assertNull(ParserFactory.detectFormat("a.doc"));
    }

    @Test
    void parserFactoryPasteUsesUtf8AndFullFallback() {
        ParserFactory factory = new ParserFactory(List.of(new TxtParser()));
        byte[] bytes = "没有任何标记的正文".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        ParsedDocument doc = factory.parse(SourceFormat.PASTE, bytes, null);
        assertFalse(doc.failed());
        assertEquals("没有任何标记的正文", doc.text());
        assertEquals(0, doc.charStart());
    }

    @Test
    void txtParserStripsBomAndHandlesGbk() {
        TxtParser parser = new TxtParser();
        byte[] body = "本院认为，成立".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        byte[] utf8Bom = new byte[body.length + 3];
        utf8Bom[0] = (byte) 0xEF;
        utf8Bom[1] = (byte) 0xBB;
        utf8Bom[2] = (byte) 0xBF;
        System.arraycopy(body, 0, utf8Bom, 3, body.length);
        ParsedDocument doc = parser.parse(utf8Bom, "a.txt");
        assertTrue(doc.text().startsWith("本院认为"));
        assertEquals(0, doc.charStart());

        byte[] gbk;
        try {
            gbk = "前文".getBytes("GB18030");
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
        ParsedDocument gbkDoc = parser.parse(gbk, "b.txt");
        assertEquals("前文", gbkDoc.text());
    }

    @Test
    void parserFactoryReturnsFailedPlaceholderForUnsupportedFormat() {
        ParserFactory factory = new ParserFactory(List.of(new TxtParser()));
        ParsedDocument doc = factory.parse(SourceFormat.PDF, new byte[0], "x.pdf");
        assertTrue(doc.failed());
        assertFalse(doc.message() == null || doc.message().isBlank());
    }
}
