package com.normalassistant.retrieval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.normalassistant.rerank.RerankClient;
import com.normalassistant.rerank.RerankException;
import com.normalassistant.rerank.RerankItem;
import com.normalassistant.rerank.RerankOptions;

class ChunkSearchServiceTest {

    private static final DocumentAccessScope NORMAL_SCOPE = DocumentAccessScope.normal(42L);

    @Test
    void shouldFuseDenseAndKeywordWithRrfThenRerankAndApplyMinScore() {
        DenseChunkRetriever dense = mock(DenseChunkRetriever.class);
        KeywordChunkRetriever keyword = mock(KeywordChunkRetriever.class);
        FakeRerankClient rerank = new FakeRerankClient(List.of(
                new RerankItem(0, 0.91),
                new RerankItem(1, 0.20),
                new RerankItem(2, 0.15)));
        when(dense.search(any(RetrievalRequest.class))).thenReturn(List.of(
                chunk(101, "切片A", 0.62),
                chunk(102, "切片B", 0.61)));
        when(keyword.search(anyString(), anyInt(), any(DocumentAccessScope.class))).thenReturn(List.of(
                chunk(102, "切片B", 8.0),
                chunk(103, "切片C", 5.0)));
        ChunkSearchService service = new ChunkSearchService(
                dense, keyword, rerank, new RerankOptions(30, 3, 0.20), new RetrievalOptions(10, 0.0, 30, 60));

        SearchOutcome outcome = service.searchWithTrace("如何安装", NORMAL_SCOPE);

        // RRF：102 同时出现在 dense#2 与 keyword#1，排第一；101 为 dense#1；103 为 keyword#2。
        assertThat(rerank.lastQuery).isEqualTo("如何安装");
        assertThat(rerank.lastDocuments).containsExactly("切片B", "切片A", "切片C");
        assertThat(rerank.lastTopN).isEqualTo(3);
        verify(keyword).search("如何安装", 30, NORMAL_SCOPE);

        assertThat(outcome.chunks()).hasSize(2);
        assertThat(outcome.chunks().get(0).chunk().chunkId()).isEqualTo(102L);
        assertThat(outcome.chunks().get(0).rerankScore()).isEqualTo(0.91);
        assertThat(outcome.chunks().get(0).vectorRank()).isEqualTo(1);
        assertThat(outcome.chunks().get(0).rerankRank()).isEqualTo(1);
        assertThat(outcome.chunks().get(1).chunk().chunkId()).isEqualTo(101L);
        assertThat(outcome.chunks().get(1).rerankScore()).isEqualTo(0.20);
        assertThat(outcome.chunks().get(1).rerankRank()).isEqualTo(2);

        SearchTrace trace = outcome.trace();
        assertThat(trace.denseCandidates()).hasSize(2);
        assertThat(trace.keywordCandidates()).hasSize(2);
        assertThat(trace.fusedCandidates()).extracting(SearchTrace.FusedCandidate::chunkId)
                .containsExactly(102L, 101L, 103L);
        assertThat(trace.fusedCandidates().get(0).denseRank()).isEqualTo(2);
        assertThat(trace.fusedCandidates().get(0).keywordRank()).isEqualTo(1);
        assertThat(trace.fusedCandidates().get(0).coarseRank()).isEqualTo(1);
        assertThat(trace.rerankCandidates()).hasSize(3);
        assertThat(trace.rerankCandidates().get(2).kept()).isFalse();
        assertThat(trace.rerankCandidates().get(2).dropReason()).contains("rerank.minScore");
        assertThat(trace.finalCandidates()).hasSize(2);
        assertThat(trace.keywordTopK()).isEqualTo(30);
        assertThat(trace.rrfK()).isEqualTo(60);
        assertThat(trace.keywordDegraded()).isFalse();
        assertThat(trace.skipReason()).isNull();
    }

    @Test
    void shouldDegradeToDenseOnlyWhenKeywordRetrievalFails() {
        DenseChunkRetriever dense = mock(DenseChunkRetriever.class);
        KeywordChunkRetriever keyword = mock(KeywordChunkRetriever.class);
        FakeRerankClient rerank = new FakeRerankClient(List.of(new RerankItem(0, 0.9)));
        when(dense.search(any(RetrievalRequest.class))).thenReturn(List.of(chunk(101, "切片A", 0.62)));
        when(keyword.search(anyString(), anyInt(), any(DocumentAccessScope.class)))
                .thenThrow(new RetrievalException("模拟全文索引缺失"));
        ChunkSearchService service = new ChunkSearchService(
                dense, keyword, rerank, new RerankOptions(30, 5, 0.2), new RetrievalOptions(10, 0.0));

        SearchOutcome outcome = service.searchWithTrace("问题", NORMAL_SCOPE);

        assertThat(outcome.chunks()).hasSize(1);
        assertThat(outcome.chunks().get(0).chunk().chunkId()).isEqualTo(101L);
        assertThat(rerank.lastDocuments).containsExactly("切片A");
        assertThat(outcome.trace().keywordDegraded()).isTrue();
        assertThat(outcome.trace().keywordError()).contains("模拟全文索引缺失");
    }

    @Test
    void shouldSkipRerankWhenBothBranchesReturnEmpty() {
        DenseChunkRetriever dense = mock(DenseChunkRetriever.class);
        KeywordChunkRetriever keyword = mock(KeywordChunkRetriever.class);
        RerankClient rerank = mock(RerankClient.class);
        when(dense.search(any(RetrievalRequest.class))).thenReturn(List.of());
        when(keyword.search(anyString(), anyInt(), any(DocumentAccessScope.class))).thenReturn(List.of());
        ChunkSearchService service = new ChunkSearchService(
                dense, keyword, rerank, new RerankOptions(30, 5, 0.2), new RetrievalOptions(10, 0.0));

        SearchOutcome outcome = service.searchWithTrace("没有命中", NORMAL_SCOPE);

        assertThat(outcome.chunks()).isEmpty();
        assertThat(outcome.trace().skipReason()).contains("混合召回无候选");
        verify(rerank, never()).rerank(anyString(), any(), anyInt());
    }

    @Test
    void shouldReturnEmptyWithoutFailingWhenRerankReturnsEmpty() {
        DenseChunkRetriever dense = mock(DenseChunkRetriever.class);
        KeywordChunkRetriever keyword = mock(KeywordChunkRetriever.class);
        FakeRerankClient rerank = new FakeRerankClient(List.of());
        when(dense.search(any(RetrievalRequest.class))).thenReturn(List.of(chunk(101, "切片A", 0.62)));
        when(keyword.search(anyString(), anyInt(), any(DocumentAccessScope.class))).thenReturn(List.of());
        ChunkSearchService service = new ChunkSearchService(
                dense, keyword, rerank, new RerankOptions(30, 5, 0.2), new RetrievalOptions(10, 0.0));

        SearchOutcome outcome = service.searchWithTrace("问题", NORMAL_SCOPE);

        assertThat(outcome.chunks()).isEmpty();
        assertThat(outcome.trace().skipReason()).contains("rerank 返回空结果");
    }

    @Test
    void shouldPropagateRerankFailure() {
        DenseChunkRetriever dense = mock(DenseChunkRetriever.class);
        KeywordChunkRetriever keyword = mock(KeywordChunkRetriever.class);
        FakeRerankClient rerank = new FakeRerankClient(List.of());
        rerank.failure = new RerankException("模拟 rerank 失败");
        when(dense.search(any(RetrievalRequest.class))).thenReturn(List.of(chunk(101, "切片A", 0.62)));
        when(keyword.search(anyString(), anyInt(), any(DocumentAccessScope.class))).thenReturn(List.of());
        ChunkSearchService service = new ChunkSearchService(
                dense, keyword, rerank, new RerankOptions(30, 5, 0.2), new RetrievalOptions(10, 0.0));

        assertThatThrownBy(() -> service.search("问题", NORMAL_SCOPE))
                .isInstanceOf(RerankException.class)
                .hasMessageContaining("模拟 rerank 失败");
    }

    @Test
    void shouldApplyTopNLimitEvenWhenMoreCandidatesPassMinScore() {
        DenseChunkRetriever dense = mock(DenseChunkRetriever.class);
        KeywordChunkRetriever keyword = mock(KeywordChunkRetriever.class);
        FakeRerankClient rerank = new FakeRerankClient(List.of(
                new RerankItem(0, 0.90),
                new RerankItem(1, 0.80),
                new RerankItem(2, 0.70)));
        when(dense.search(any(RetrievalRequest.class))).thenReturn(List.of(
                chunk(101, "切片A", 0.62),
                chunk(102, "切片B", 0.61),
                chunk(103, "切片C", 0.60)));
        when(keyword.search(anyString(), anyInt(), any(DocumentAccessScope.class))).thenReturn(List.of());
        ChunkSearchService service = new ChunkSearchService(
                dense, keyword, rerank, new RerankOptions(30, 2, 0.2), new RetrievalOptions(10, 0.0));

        SearchOutcome outcome = service.searchWithTrace("问题", NORMAL_SCOPE);

        assertThat(outcome.chunks()).extracting(item -> item.chunk().chunkId())
                .containsExactly(101L, 102L);
        assertThat(outcome.trace().rerankCandidates().get(2).dropReason()).contains("超出 topN");
        verify(keyword).search(eq("问题"), eq(30), eq(NORMAL_SCOPE));
    }

    @Test
    void shouldFuseWithReciprocalRankFormulaAndKeepDenseChunkRepresentative() {
        RetrievedChunk dense101 = chunk(101, "切片A", 0.62);
        RetrievedChunk dense102 = chunk(102, "切片B", 0.61);
        RetrievedChunk keyword102 = chunk(102, "切片B-kw", 8.0);
        RetrievedChunk keyword103 = chunk(103, "切片C", 5.0);

        List<ChunkSearchService.FusedCandidate> fused = ChunkSearchService.fuse(
                List.of(dense101, dense102),
                List.of(keyword102, keyword103),
                60,
                2);

        assertThat(fused).hasSize(2);
        assertThat(fused.get(0).chunk().chunkId()).isEqualTo(102L);
        assertThat(fused.get(0).chunk().text()).isEqualTo("切片B");
        assertThat(fused.get(0).fusionScore()).isCloseTo(1.0 / 62 + 1.0 / 61, org.assertj.core.data.Offset.offset(1e-12));
        assertThat(fused.get(0).denseRank()).isEqualTo(2);
        assertThat(fused.get(0).keywordRank()).isEqualTo(1);
        assertThat(fused.get(1).chunk().chunkId()).isEqualTo(101L);
        assertThat(fused.get(1).fusionScore()).isCloseTo(1.0 / 61, org.assertj.core.data.Offset.offset(1e-12));
    }

    private static RetrievedChunk chunk(int chunkId, String text, double score) {
        return new RetrievedChunk(
                "point-" + chunkId,
                chunkId,
                3L,
                7L,
                chunkId - 100,
                text,
                20,
                "第1章",
                "PUBLIC",
                0L,
                score);
    }

    private static class FakeRerankClient implements RerankClient {

        private final List<RerankItem> results;
        String lastQuery;
        List<String> lastDocuments;
        int lastTopN;
        RuntimeException failure;

        FakeRerankClient(List<RerankItem> results) {
            this.results = results;
        }

        @Override
        public List<RerankItem> rerank(String query, List<String> documents, int topN) {
            lastQuery = query;
            lastDocuments = documents;
            lastTopN = topN;
            if (failure != null) {
                throw failure;
            }
            return results;
        }
    }
}
