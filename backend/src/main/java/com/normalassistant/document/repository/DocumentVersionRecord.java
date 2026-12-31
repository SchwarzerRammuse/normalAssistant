package com.normalassistant.document.repository;

import java.time.LocalDateTime;

/** document_version 表记录。 */
public record DocumentVersionRecord(
        long id,
        long documentId,
        int versionNo,
        String originalFilename,
        String fileType,
        String relativePath,
        String fileHash,
        long fileSize,
        String status,
        boolean activateAfterIndex,
        int chunkCount,
        int charCount,
        int tokenCount,
        String errorMessage,
        Long createdBy,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        LocalDateTime indexedAt) {
}
