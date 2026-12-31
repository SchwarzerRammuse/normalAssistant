package com.normalassistant.indexing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;

import com.normalassistant.document.repository.DocumentChunkRecord;

class ChunkVectorIndexServiceTest {

    @Test
    void shouldIndexPendingChunksInBatchesAndBuildPayloadMetadata() {
        InMemoryChunkIndexRepository repository = new InMemoryChunkIndexRepository();
        for (int i = 1; i <= 5; i++) {
            repository.pending.add(chunk(100 + i, 7, 3, i));
        }
        FakeVectorStore vectorStore = new FakeVectorStore();
        ChunkVectorIndexService service = new ChunkVectorIndexService(repository, vectorStore, 2);

        VectorIndexResult result = service.indexPending(7);

        assertThat(result.versionId()).isEqualTo(7L);
        assertThat(result.indexedCount()).isEqualTo(5);
        assertThat(vectorStore.addBatchSizes).containsExactly(2, 2, 1);
        assertThat(vectorStore.addedDocuments).hasSize(5);
        assertThat(repository.pending).isEmpty();
        assertThat(repository.indexedPointIds).hasSize(5);
        assertThat(repository.indexedPointIds.get(101L)).isEqualTo(ChunkPointIds.forChunk(101L));

        Document first = vectorStore.addedDocuments.get(0);
        assertThat(first.getId()).isEqualTo(ChunkPointIds.forChunk(101L));
        assertThat(first.getText()).isEqualTo("切片正文-101");
        Map<String, Object> metadata = first.getMetadata();
        assertThat(metadata.get("chunk_id")).isEqualTo(101);
        assertThat(metadata.get("document_id")).isEqualTo(3);
        assertThat(metadata.get("version_id")).isEqualTo(7);
        assertThat(metadata.get("chunk_index")).isEqualTo(1);
        assertThat(metadata.get("token_count")).isEqualTo(100);
        assertThat(metadata.get("visibility")).isEqualTo("PUBLIC");
        assertThat(metadata.get("owner_user_id")).isEqualTo(9);
        assertThat(metadata.get("heading_path")).isEqualTo("第1章");
        assertThat(metadata.get("source_type")).isEqualTo("text");
    }

    @Test
    void shouldMarkFailedBatchAndStopWhenVectorStoreFails() {
        InMemoryChunkIndexRepository repository = new InMemoryChunkIndexRepository();
        for (int i = 1; i <= 3; i++) {
            repository.pending.add(chunk(100 + i, 7, 3, i));
        }
        FakeVectorStore vectorStore = new FakeVectorStore();
        vectorStore.failOnCall = 2;
        ChunkVectorIndexService service = new ChunkVectorIndexService(repository, vectorStore, 2);

        assertThatThrownBy(() -> service.indexPending(7))
                .isInstanceOf(VectorIndexException.class)
                .hasMessageContaining("versionId=7")
                .hasCauseInstanceOf(IllegalStateException.class);

        // 第一批 2 条成功；第二批 1 条失败并标记 failed；不会继续循环。
        assertThat(vectorStore.addBatchSizes).containsExactly(2, 1);
        assertThat(repository.indexedPointIds.keySet()).containsExactly(101L, 102L);
        assertThat(repository.failed).extracting(ChunkIndexRecord::id).containsExactly(103L);
        assertThat(repository.pending).isEmpty();
    }

    @Test
    void shouldResetFailedChunksAndRetryWithSamePointId() {
        InMemoryChunkIndexRepository repository = new InMemoryChunkIndexRepository();
        repository.failed.add(chunk(201L, 9, 3, 1));
        FakeVectorStore vectorStore = new FakeVectorStore();
        ChunkVectorIndexService service = new ChunkVectorIndexService(repository, vectorStore, 8);

        VectorIndexResult result = service.retryFailed(9);

        assertThat(result.indexedCount()).isEqualTo(1);
        assertThat(repository.failed).isEmpty();
        assertThat(repository.pending).isEmpty();
        assertThat(repository.indexedPointIds).containsEntry(201L, ChunkPointIds.forChunk(201L));
        assertThat(vectorStore.addedDocuments).extracting(Document::getId)
                .containsExactly(ChunkPointIds.forChunk(201L));
    }

    @Test
    void shouldReturnZeroWhenNoPendingChunks() {
        InMemoryChunkIndexRepository repository = new InMemoryChunkIndexRepository();
        FakeVectorStore vectorStore = new FakeVectorStore();
        ChunkVectorIndexService service = new ChunkVectorIndexService(repository, vectorStore, 4);

        VectorIndexResult result = service.indexPending(7);

        assertThat(result.indexedCount()).isZero();
        assertThat(vectorStore.addBatchSizes).isEmpty();
    }

    @Test
    void shouldRejectInvalidArguments() {
        InMemoryChunkIndexRepository repository = new InMemoryChunkIndexRepository();
        FakeVectorStore vectorStore = new FakeVectorStore();

        assertThatThrownBy(() -> new ChunkVectorIndexService(repository, vectorStore, 0))
                .isInstanceOf(IllegalArgumentException.class);
        ChunkVectorIndexService service = new ChunkVectorIndexService(repository, vectorStore, 4);
        assertThatThrownBy(() -> service.indexPending(0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.retryFailed(0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static ChunkIndexRecord chunk(long id, long versionId, long documentId, int chunkIndex) {
        return new ChunkIndexRecord(
                id,
                documentId,
                versionId,
                chunkIndex,
                "切片正文-" + id,
                100,
                "第1章",
                "text",
                "PUBLIC",
                9L);
    }

    private static class InMemoryChunkIndexRepository implements ChunkIndexRepository {

        final List<ChunkIndexRecord> pending = new ArrayList<>();
        final List<ChunkIndexRecord> failed = new ArrayList<>();
        final Map<Long, String> indexedPointIds = new LinkedHashMap<>();

        @Override
        public List<ChunkIndexRecord> findPendingChunks(long versionId, int limit) {
            return pending.stream()
                    .filter(c -> c.versionId() == versionId)
                    .limit(limit)
                    .toList();
        }

        @Override
        public void markIndexed(long chunkId, String qdrantPointId) {
            pending.removeIf(c -> c.id() == chunkId);
            indexedPointIds.put(chunkId, qdrantPointId);
        }

        @Override
        public void markFailed(long chunkId) {
            ChunkIndexRecord removed = pending.stream()
                    .filter(c -> c.id() == chunkId)
                    .findFirst()
                    .orElseThrow();
            pending.remove(removed);
            failed.add(removed);
        }

        @Override
        public int resetFailedToPending(long versionId) {
            List<ChunkIndexRecord> toReset = failed.stream()
                    .filter(c -> c.versionId() == versionId)
                    .toList();
            failed.removeAll(toReset);
            pending.addAll(toReset);
            return toReset.size();
        }

        @Override
        public int resetAllToPending(long versionId) {
            return 0;
        }

        @Override
        public ChunkStatusCounts countByStatus(long versionId) {
            return new ChunkStatusCounts(pending.size() + failed.size() + indexedPointIds.size(),
                    pending.size(), indexedPointIds.size(), failed.size(), 0);
        }

        @Override
        public List<DocumentChunkRecord> listChunks(
                long versionId, String status, String keyword, int offset, int limit) {
            return List.of();
        }

        @Override
        public long countChunks(long versionId, String status, String keyword) {
            return 0;
        }
    }

    private static class FakeVectorStore implements VectorStore {

        final List<Document> addedDocuments = new ArrayList<>();
        final List<Integer> addBatchSizes = new ArrayList<>();
        int addCalls;
        Integer failOnCall;

        @Override
        public void add(List<Document> documents) {
            addCalls++;
            addBatchSizes.add(documents.size());
            if (failOnCall != null && addCalls == failOnCall) {
                throw new IllegalStateException("模拟 Qdrant/embedding 失败");
            }
            addedDocuments.addAll(documents);
        }

        @Override
        public void delete(List<String> idList) {
        }

        @Override
        public void delete(Filter.Expression filterExpression) {
        }

        @Override
        public List<Document> similaritySearch(SearchRequest request) {
            return List.of();
        }
    }
}
