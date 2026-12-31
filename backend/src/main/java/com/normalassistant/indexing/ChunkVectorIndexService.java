package com.normalassistant.indexing;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * 把 MySQL 中 pending 的文档切片向量化并写入 Qdrant。
 *
 * <p>embedding 与 Qdrant 写入交给 Spring AI 的 EmbeddingModel / QdrantVectorStore：
 * - Document id 使用 ChunkPointIds 生成的确定性 UUID；
 * - 正文写入 Qdrant 的 text payload（content-field-name=text）；
 * - metadata 写入 chunk_id / document_id / version_id / chunk_index / token_count /
 *   visibility / owner_user_id / heading_path / source_type，用于检索过滤与引用定位；
 * - 每批 upsert 成功后再把 MySQL 切片置为 indexed 并回填 qdrant_point_id。</p>
 *
 * <p>不包大事务：外部 embedding 与 Qdrant 无法回滚；每批独立提交，失败批次标记 failed，
 * 重试时使用同一个 UUID 覆盖 Qdrant 点，保证幂等。</p>
 */
@Service
public class ChunkVectorIndexService {

    private static final Logger log = LoggerFactory.getLogger(ChunkVectorIndexService.class);

    private final ChunkIndexRepository repository;
    private final VectorStore vectorStore;
    private final int batchSize;

    public ChunkVectorIndexService(
            ChunkIndexRepository repository,
            VectorStore vectorStore,
            @Value("${normalassistant.indexing.batch-size:32}") int batchSize) {
        if (batchSize <= 0) {
            throw new IllegalArgumentException("batchSize 必须大于 0");
        }
        this.repository = repository;
        this.vectorStore = vectorStore;
        this.batchSize = batchSize;
    }

    public VectorIndexResult indexPending(long versionId) {
        if (versionId <= 0) {
            throw new IllegalArgumentException("versionId 必须大于 0");
        }
        int indexed = 0;
        while (true) {
            List<ChunkIndexRecord> batch = repository.findPendingChunks(versionId, batchSize);
            if (batch.isEmpty()) {
                break;
            }

            List<Document> documents = new ArrayList<>(batch.size());
            for (ChunkIndexRecord chunk : batch) {
                documents.add(toDocument(chunk));
            }

            try {
                vectorStore.add(documents);
            } catch (RuntimeException ex) {
                markFailedQuietly(batch, ex);
                throw new VectorIndexException(
                        "向量化写入 Qdrant 失败，versionId=" + versionId + "，batchSize=" + batch.size(), ex);
            }

            for (ChunkIndexRecord chunk : batch) {
                repository.markIndexed(chunk.id(), ChunkPointIds.forChunk(chunk.id()));
            }
            indexed += batch.size();
            log.info("文档版本 {} 向量化进度：本批 {} 条，累计 {} 条", versionId, batch.size(), indexed);
        }
        return new VectorIndexResult(versionId, indexed);
    }

    /** 将 failed 切片重置为 pending 后重试。 */
    public VectorIndexResult retryFailed(long versionId) {
        if (versionId <= 0) {
            throw new IllegalArgumentException("versionId 必须大于 0");
        }
        int reset = repository.resetFailedToPending(versionId);
        log.info("文档版本 {} 重置 failed 切片 {} 条", versionId, reset);
        return indexPending(versionId);
    }

    public int batchSize() {
        return batchSize;
    }

    private Document toDocument(ChunkIndexRecord chunk) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        // Spring AI QdrantValueFactory 只会把 Integer 写成数值，Long 会变字符串，导致数值过滤匹配不上。
        metadata.put("chunk_id", Math.toIntExact(chunk.id()));
        metadata.put("document_id", Math.toIntExact(chunk.documentId()));
        metadata.put("version_id", Math.toIntExact(chunk.versionId()));
        metadata.put("chunk_index", chunk.chunkIndex());
        metadata.put("token_count", chunk.tokenCount());
        metadata.put("visibility", chunk.visibility());
        metadata.put("owner_user_id", chunk.ownerUserId() == null ? 0 : Math.toIntExact(chunk.ownerUserId()));
        metadata.put("heading_path", chunk.headingPath() == null ? "" : chunk.headingPath());
        metadata.put("source_type", chunk.sourceType() == null || chunk.sourceType().isBlank()
                ? "text" : chunk.sourceType());
        return Document.builder()
                .id(ChunkPointIds.forChunk(chunk.id()))
                .text(chunk.text())
                .metadata(metadata)
                .build();
    }

    private void markFailedQuietly(List<ChunkIndexRecord> batch, RuntimeException original) {
        for (ChunkIndexRecord chunk : batch) {
            try {
                repository.markFailed(chunk.id());
            } catch (RuntimeException markEx) {
                original.addSuppressed(markEx);
            }
        }
    }
}
