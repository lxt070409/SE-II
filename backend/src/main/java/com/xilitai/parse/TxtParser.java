package com.xilitai.parse;

import org.springframework.stereotype.Component;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

@Component
public class TxtParser implements DocumentParser {

    private static final Charset GB18030 = Charset.forName("GB18030");

    @Override
    public SourceFormat format() {
        return SourceFormat.TXT;
    }

    @Override
    public ParsedDocument parse(byte[] content, String fileName) {
        String text = decode(content == null ? new byte[0] : content);
        return CandidateExtractor.extract(text);
    }

    private String decode(byte[] content) {
        String text = decodeStrict(content, StandardCharsets.UTF_8);
        if (text == null) {
            text = new String(content, GB18030);
        }
        if (text.startsWith("\uFEFF")) {
            text = text.substring(1);
        }
        return text;
    }

    private String decodeStrict(byte[] content, Charset charset) {
        try {
            return charset.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(content))
                    .toString();
        } catch (CharacterCodingException ex) {
            return null;
        }
    }
}