package com.normalassistant.document.parser;

import java.io.InputStream;

/** 文档解析器 SPI：把不同格式转成统一的 {@link DocumentBlock} 序列。 */
public interface DocumentParser {

    /** 支持的文件类型，小写不带点，如 md / txt / docx。 */
    String fileType();

    ParsedDocument parse(InputStream inputStream, String filename);
}
