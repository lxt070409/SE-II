package com.xilitai.parse;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** UC-02 文书解析：TXT/DOCX/PDF 三格式与 ParserFactory 兜底语义。 */
class ParserTest {

    private static byte[] docxBytes(String text) throws Exception {
        try (XWPFDocument document = new XWPFDocument();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            XWPFParagraph paragraph = document.createParagraph();
            XWPFRun run = paragraph.createRun();
            run.setText(text);
            document.write(out);
            return out.toByteArray();
        }
    }

    private static byte[] pdfBytes(String text) throws Exception {
        try (PDDocument document = new PDDocument();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage();
            document.addPage(page);
            try (PDPageContentStream stream = new PDPageContentStream(document, page)) {
                stream.beginText();
                stream.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                stream.newLineAtOffset(72, 720);
                stream.showText(text);
                stream.endText();
            }
            document.save(out);
            return out.toByteArray();
        }
    }

    @Test
    void docxParserExtractsMarkerRange() throws Exception {
        String text = "前文。本院经审理认为，合同有效。";
        ParsedDocument doc = new DocxParser().parse(docxBytes(text), "case.docx");

        assertFalse(doc.failed());
        assertTrue(doc.text().contains("本院经审理认为"));
        assertEquals(text.indexOf("本院经审理认为"), doc.charStart());
        assertEquals(0.95, doc.confidence());
        assertFalse(doc.candidates().isEmpty());
    }

    @Test
    void docxParserRejectsBrokenPackage() {
        DocumentParseException ex = assertThrows(DocumentParseException.class,
                () -> new DocxParser().parse("not-a-docx".getBytes(), "x.docx"));
        assertTrue(ex.getMessage().startsWith("DOCX 解析失败："));
    }

    @Test
    void txtParserTreatsNullContentAsFailed() {
        ParsedDocument doc = new TxtParser().parse(null, "x.txt");
        assertTrue(doc.failed());
        assertEquals("未解析到可读文本", doc.message());
    }

    @Test
    void pdfParserExtractsFallbackRange() throws Exception {
        ParsedDocument doc = new PdfParser().parse(pdfBytes("The court holds the contract is valid."), "x.pdf");

        assertFalse(doc.failed());
        assertTrue(doc.text().contains("court holds"));
        assertEquals(0, doc.charStart());
        assertTrue(doc.charEnd() > 0);
        assertEquals(0.60, doc.confidence());
        assertTrue(doc.message().contains("未定位"));
    }

    @Test
    void pdfParserRejectsBrokenStream() {
        DocumentParseException ex = assertThrows(DocumentParseException.class,
                () -> new PdfParser().parse("not-a-pdf".getBytes(), "x.pdf"));
        assertEquals("PDF 文本提取失败，可改用纯文本粘贴或人工校正", ex.getMessage());
    }

    @Test
    void parserFactoryWrapsParseExceptionIntoPlaceholder() {
        DocumentParser broken = new DocumentParser() {
            @Override
            public SourceFormat format() {
                return SourceFormat.PDF;
            }

            @Override
            public ParsedDocument parse(byte[] content, String fileName) {
                throw new DocumentParseException("解析失败", new IllegalStateException("boom"));
            }
        };
        ParsedDocument doc = new ParserFactory(List.of(broken)).parse(SourceFormat.PDF, new byte[0], "x.pdf");

        assertTrue(doc.failed());
        assertEquals("解析失败", doc.message());
        assertEquals(0.0, doc.confidence());
        assertTrue(doc.candidates().isEmpty());
    }

    @Test
    void parserFactoryReportsMissingParser() {
        ParsedDocument doc = new ParserFactory(List.of()).parse(SourceFormat.DOCX, new byte[0], "x.docx");
        assertTrue(doc.failed());
        assertNull(doc.charStart());
        assertTrue(doc.message().contains("不支持的文书格式：DOCX"));
    }
}
