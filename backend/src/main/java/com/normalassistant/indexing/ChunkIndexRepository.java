package com.normalassistant.indexing;

import java.util.List;

import com.normalassistant.document.repository.DocumentChunkRecord;

/** 切片向量化状态与索引重试相关的持久化操作。 */
public interface ChunkIndexRepository {

    List<ChunkIndexRecord> findPendingChunks(long versionId, int limit);

    void markIndexed(long chunkId, String qdrantPointId);

    void markFailed(long chunkId);

    int resetFailedToPending(long versionId);

    /** 把版本内所有切片重置为 pending 并清掉 Qdrant 点 id（回滚重建索引时使用）。 */
    int resetAllToPending(long versionId);

    ChunkStatusCounts countByStatus(long versionId);

    List<DocumentChunkRecord> listChunks(long versionId, String status, String keyword, int offset, int limit);

    long countChunks(long versionId, String status, String keyword);
}
