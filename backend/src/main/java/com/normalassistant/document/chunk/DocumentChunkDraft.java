package com.normalassistant.document.chunk;

/** 待入库的文档切片草稿。 */
public record DocumentChunkDraft(
        int chunkIndex,
        String text,
        int tokenCount,
        String headingPath,
        Integer blockStart,
        Integer blockEnd,
        String contentHash) {
}
