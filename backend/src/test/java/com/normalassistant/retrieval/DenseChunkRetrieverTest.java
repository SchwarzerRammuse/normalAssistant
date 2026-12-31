package com.normalassistant.retrieval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.ai.vectorstore.filter.Filter.ExpressionType;

import com.normalassistant.document.repository.DocumentRepository;

class DenseChunkRetrieverTest {

    @Test
    void shouldBuildVersionAndPermissionFilterForNormalUserAndMapDocuments() {
        DocumentRepository repository = mock(DocumentRepository.class);
        when(repository.findActiveVersionIds()).thenReturn(List.of(11L, 22L));
        FakeVectorStore vectorStore = new FakeVectorStore();
        vectorStore.documents = List.of(document(
                "11111111-1111-3111-8111-111111111111",
                "切片正文",
                101, 3, 11, 2, 80, "第1章 > 安装", "PUBLIC", 0L, 0.83));
        DenseChunkRetriever retriever = new DenseChunkRetriever(vectorStore, repository);

        List<RetrievedChunk> results = retriever.search(new RetrievalRequest(
                "  如何安装  ", 10, 0.25, DocumentAccessScope.normal(42L)));

        SearchRequest captured = vectorStore.lastRequest;
        assertThat(captured.getQuery()).isEqualTo("如何安装");
        assertThat(captured.getTopK()).isEqualTo(10);
        assertThat(captured.getSimilarityThreshold()).isEqualTo(0.25);

        Filter.Expression filter = captured.getFilterExpression();
        assertThat(filter.type()).isEqualTo(ExpressionType.AND);
        Filter.Expression versionFilter = (Filter.Expression) filter.left();
        assertThat(versionFilter.type()).isEqualTo(ExpressionType.IN);
        assertThat(((Filter.Key) versionFilter.left()).key()).isEqualTo("version_id");
        assertThat(((List<?>) ((Filter.Value) versionFilter.right()).value()).stream()
                .map(value -> ((Number) value).intValue()).toList()).containsExactly(11, 22);

        Filter.Expression permissionFilter = (Filter.Expression) filter.right();
        assertThat(permissionFilter.type()).isEqualTo(ExpressionType.OR);
        assertThat(permissionFilter.toString()).contains("visibility").contains("PUBLIC")
                .contains("owner_user_id").contains("42");

        assertThat(results).hasSize(1);
        RetrievedChunk chunk = results.get(0);
        assertThat(chunk.pointId()).isEqualTo("11111111-1111-3111-8111-111111111111");
        assertThat(chunk.chunkId()).isEqualTo(101L);
        assertThat(chunk.documentId()).isEqualTo(3L);
        assertThat(chunk.versionId()).isEqualTo(11L);
        assertThat(chunk.chunkIndex()).isEqualTo(2);
        assertThat(chunk.text()).isEqualTo("切片正文");
        assertThat(chunk.tokenCount()).isEqualTo(80);
        assertThat(chunk.headingPath()).isEqualTo("第1章 > 安装");
        assertThat(chunk.visibility()).isEqualTo("PUBLIC");
        assertThat(chunk.ownerUserId()).isZero();
        assertThat(chunk.score()).isEqualTo(0.83);
    }

    @Test
    void shouldOnlyFilterActiveVersionsForAdmin() {
        DocumentRepository repository = mock(DocumentRepository.class);
        when(repository.findActiveVersionIds()).thenReturn(List.of(11L));
        FakeVectorStore vectorStore = new FakeVectorStore();
        DenseChunkRetriever retriever = new DenseChunkRetriever(vectorStore, repository);

        retriever.search(new RetrievalRequest("问题", 5, 0.0, DocumentAccessScope.admin(1L)));

        Filter.Expression filter = vectorStore.lastRequest.getFilterExpression();
        assertThat(filter.type()).isEqualTo(ExpressionType.IN);
        assertThat(((Filter.Key) filter.left()).key()).isEqualTo("version_id");
        assertThat(((List<?>) ((Filter.Value) filter.right()).value()).stream()
                .map(value -> ((Number) value).intValue()).toList()).containsExactly(11);
        assertThat(filter.toString()).doesNotContain("visibility").doesNotContain("owner_user_id");
    }

    @Test
    void shouldSkipVectorStoreWhenThereIsNoActiveVersion() {
        DocumentRepository repository = mock(DocumentRepository.class);
        when(repository.findActiveVersionIds()).thenReturn(List.of());
        FakeVectorStore vectorStore = new FakeVectorStore();
        DenseChunkRetriever retriever = new DenseChunkRetriever(vectorStore, repository);

        List<RetrievedChunk> results = retriever.search(
                new RetrievalRequest("问题", 5, 0.0, DocumentAccessScope.admin(1L)));

        assertThat(results).isEmpty();
        assertThat(vectorStore.searchCalls).isZero();
    }

    @Test
    void shouldWrapInvalidMetadataInRetrievalException() {
        DocumentRepository repository = mock(DocumentRepository.class);
        when(repository.findActiveVersionIds()).thenReturn(List.of(11L));
        FakeVectorStore vectorStore = new FakeVectorStore();
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("chunk_id", 101);
        vectorStore.documents = List.of(Document.builder()
                .id("bad-metadata")
                .text("切片")
                .metadata(metadata)
                .score(0.5)
                .build());
        DenseChunkRetriever retriever = new DenseChunkRetriever(vectorStore, repository);

        assertThatThrownBy(() -> retriever.search(
                new RetrievalRequest("问题", 5, 0.0, DocumentAccessScope.admin(1L))))
                .isInstanceOf(RetrievalException.class)
                .hasMessageContaining("元数据不合法");
    }

    private static Document document(
            String id,
            String text,
            int chunkId,
            int documentId,
            int versionId,
            int chunkIndex,
            int tokenCount,
            String headingPath,
            String visibility,
            long ownerUserId,
            double score) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("chunk_id", chunkId);
        metadata.put("document_id", documentId);
        metadata.put("version_id", versionId);
        metadata.put("chunk_index", chunkIndex);
        metadata.put("token_count", tokenCount);
        metadata.put("heading_path", headingPath);
        metadata.put("visibility", visibility);
        metadata.put("owner_user_id", (int) ownerUserId);
        metadata.put("source_type", "text");
        return Document.builder()
                .id(id)
                .text(text)
                .metadata(metadata)
                .score(score)
                .build();
    }

    private static class FakeVectorStore implements VectorStore {

        List<Document> documents = List.of();
        SearchRequest lastRequest;
        int searchCalls;

        @Override
        public void add(List<Document> documents) {
        }

        @Override
        public void delete(List<String> idList) {
        }

        @Override
        public void delete(Filter.Expression filterExpression) {
        }

        @Override
        public List<Document> similaritySearch(SearchRequest request) {
            searchCalls++;
            lastRequest = request;
            return documents == null ? new ArrayList<>() : documents;
        }
    }
}
