package com.normalassistant.indexing;

/** 待向量化切片及其写入 Qdrant payload 所需的元数据。 */
public record ChunkIndexRecord(
        long id,
        long documentId,
        long versionId,
        int chunkIndex,
        String text,
        int tokenCount,
        String headingPath,
        String sourceType,
        String visibility,
        Long ownerUserId) {
}
