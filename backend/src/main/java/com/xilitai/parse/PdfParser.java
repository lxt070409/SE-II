package com.xilitai.parse;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.stereotype.Component;

import java.io.IOException;

@Component
public class PdfParser implements DocumentParser {

    @Override
    public SourceFormat format() {
        return SourceFormat.PDF;
    }

    @Override
    public ParsedDocument parse(byte[] content, String fileName) {
        try (PDDocument document = Loader.loadPDF(content)) {
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            String text = stripper.getText(document);
            return CandidateExtractor.extract(text);
        } catch (IOException | RuntimeException ex) {
            throw new DocumentParseException("PDF 文本提取失败，可改用纯文本粘贴或人工校正", ex);
        }
    }
}