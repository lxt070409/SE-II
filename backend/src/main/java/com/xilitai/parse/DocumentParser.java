package com.xilitai.parse;

public interface DocumentParser {

    SourceFormat format();

    ParsedDocument parse(byte[] content, String fileName);
}