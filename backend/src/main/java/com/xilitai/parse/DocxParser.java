package com.xilitai.parse;

import org.apache.poi.xwpf.extractor.XWPFWordExtractor;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.IOException;

@Component
public class DocxParser implements DocumentParser {

    @Override
    public SourceFormat format() {
        return SourceFormat.DOCX;
    }

    @Override
    public ParsedDocument parse(byte[] content, String fileName) {
        try (ByteArrayInputStream input = new ByteArrayInputStream(content);
             XWPFDocument document = new XWPFDocument(input);
             XWPFWordExtractor extractor = new XWPFWordExtractor(document)) {
            return CandidateExtractor.extract(extractor.getText());
        } catch (IOException | RuntimeException ex) {
            throw new DocumentParseException("DOCX 解析失败：" + ex.getMessage(), ex);
        }
    }
}