package com.xilitai.parse;

import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** 解析器工厂：按来源格式选择 Parser；PDF 失败不抛到业务层，返回失败占位结果。 */
@Component
public class ParserFactory {

    private final Map<SourceFormat, DocumentParser> parsers = new EnumMap<>(SourceFormat.class);

    public ParserFactory(List<DocumentParser> parserList) {
        for (DocumentParser parser : parserList) {
            parsers.put(parser.format(), parser);
        }
    }

    public ParsedDocument parse(SourceFormat format, byte[] content, String fileName) {
        if (format == SourceFormat.PASTE) {
            return CandidateExtractor.extract(new String(content == null ? new byte[0] : content,
                    java.nio.charset.StandardCharsets.UTF_8));
        }
        DocumentParser parser = parsers.get(format);
        if (parser == null) {
            return new ParsedDocument("", null, null, null, List.of(), "不支持的文书格式：" + format);
        }
        try {
            return parser.parse(content, fileName);
        } catch (DocumentParseException ex) {
            return new ParsedDocument("", null, null, 0.0, List.of(), ex.getMessage());
        }
    }

    public static SourceFormat detectFormat(String fileName) {
        String name = fileName == null ? "" : fileName.toLowerCase();
        if (name.endsWith(".docx")) {
            return SourceFormat.DOCX;
        }
        if (name.endsWith(".pdf")) {
            return SourceFormat.PDF;
        }
        if (name.endsWith(".txt")) {
            return SourceFormat.TXT;
        }
        return null;
    }
}