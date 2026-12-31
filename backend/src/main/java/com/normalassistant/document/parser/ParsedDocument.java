package com.normalassistant.document.parser;

import java.util.List;

/** 文档解析结果：统一文档块列表 + 提取出的总字符数。 */
public record ParsedDocument(List<DocumentBlock> blocks, int charCount) {

    public ParsedDocument {
        blocks = blocks == null ? List.of() : List.copyOf(blocks);
    }
}
