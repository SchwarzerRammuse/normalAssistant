package com.normalassistant.document.repository;

import java.time.LocalDateTime;

/** document_chunk 表记录。 */
public record DocumentChunkRecord(
        long id,
        long documentId,
        long versionId,
        int chunkIndex,
        String text,
        int tokenCount,
        String headingPath,
        Integer blockStart,
        Integer blockEnd,
        String contentHash,
        String qdrantPointId,
        String embeddingStatus,
        LocalDateTime createdAt) {
}
