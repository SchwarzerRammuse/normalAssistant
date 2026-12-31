package com.normalassistant.retrieval;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.normalassistant.rerank.RerankClient;
import com.normalassistant.rerank.RerankException;
import com.normalassistant.rerank.RerankItem;
import com.normalassistant.rerank.RerankOptions;

/**
 * 混合检索流水线：
 * dense 向量召回 + MySQL 全文关键词召回 -> RRF 融合取前 candidateTopK 条 -> rerank 精排
 * -> 丢弃低于 rerank.min_score 的候选 -> 最多保留 topN 条。
 *
 * <p>关键词分支失败时降级为仅向量召回并记录 WARN，不阻塞检索；rerank 失败直接抛 RerankException。
 * dense 与 keyword 两个分支都使用同一份 active version 与文档可见性范围。</p>
 */
@Service
public class ChunkSearchService {

    private static final Logger log = LoggerFactory.getLogger(ChunkSearchService.class);

    private final DenseChunkRetriever denseRetriever;
    private final KeywordChunkRetriever keywordRetriever;
    private final RerankClient rerankClient;
    private final RerankOptions rerankOptions;
    private final RetrievalOptions retrievalDefaults;

    public ChunkSearchService(
            DenseChunkRetriever denseRetriever,
            KeywordChunkRetriever keywordRetriever,
            RerankClient rerankClient,
            RerankOptions rerankOptions,
            RetrievalOptions retrievalDefaults) {
        this.denseRetriever = Objects.requireNonNull(denseRetriever, "denseRetriever 不能为空");
        this.keywordRetriever = Objects.requireNonNull(keywordRetriever, "keywordRetriever 不能为空");
        this.rerankClient = Objects.requireNonNull(rerankClient, "rerankClient 不能为空");
        this.rerankOptions = Objects.requireNonNull(rerankOptions, "rerankOptions 不能为空");
        this.retrievalDefaults = Objects.requireNonNull(retrievalDefaults, "retrievalDefaults 不能为空");
    }

    /** 使用 application.yml 默认参数执行混合召回 + rerank。 */
    public List<RerankedChunk> search(String query, DocumentAccessScope scope) {
        return searchWithTrace(query, scope).chunks();
    }

    public SearchOutcome searchWithTrace(String query, DocumentAccessScope scope) {
        RetrievalRequest denseRequest = new RetrievalRequest(
                query,
                retrievalDefaults.topK(),
                retrievalDefaults.similarityThreshold(),
                scope);
        return searchWithTrace(
                denseRequest,
                retrievalDefaults.keywordTopK(),
                retrievalDefaults.rrfK(),
                rerankOptions.candidateTopK(),
                rerankOptions.topN(),
                rerankOptions.minScore());
    }

    /** 兼容旧调用：粗召回 topK 同时作为融合候选上限，其余参数用默认值。 */
    public List<RerankedChunk> search(RetrievalRequest coarseRequest, int topN, double minScore) {
        return searchWithTrace(coarseRequest, topN, minScore).chunks();
    }

    public SearchOutcome searchWithTrace(RetrievalRequest coarseRequest, int topN, double minScore) {
        return searchWithTrace(
                coarseRequest,
                retrievalDefaults.keywordTopK(),
                retrievalDefaults.rrfK(),
                coarseRequest.topK(),
                topN,
                minScore);
    }

    /**
     * 完整参数入口：dense 请求（topK、similarityThreshold、scope）、关键词 topK、RRF k、
     * 融合候选上限 candidateTopK、rerank 保留条数 topN 与最低分 minScore 均由调用方传入。
     */
    public SearchOutcome searchWithTrace(
            RetrievalRequest denseRequest,
            int keywordTopK,
            int rrfK,
            int candidateTopK,
            int topN,
            double minScore) {
        Objects.requireNonNull(denseRequest, "denseRequest 不能为空");
        if (keywordTopK <= 0) {
            throw new IllegalArgumentException("keywordTopK 必须大于 0");
        }
        if (rrfK <= 0) {
            throw new IllegalArgumentException("rrfK 必须大于 0");
        }
        if (candidateTopK <= 0) {
            throw new IllegalArgumentException("candidateTopK 必须大于 0");
        }
        if (topN <= 0) {
            throw new IllegalArgumentException("topN 必须大于 0");
        }
        if (Double.isNaN(minScore) || minScore < 0 || minScore > 1) {
            throw new IllegalArgumentException("minScore 必须在 [0, 1] 范围内");
        }
        long startNanos = System.nanoTime();

        List<RetrievedChunk> denseCandidates = denseRetriever.search(denseRequest);
        KeywordOutcome keywordOutcome = keywordSearch(denseRequest, keywordTopK);
        List<RetrievedChunk> keywordCandidates = keywordOutcome.candidates();

        List<FusedCandidate> candidates = fuse(
                denseCandidates,
                keywordCandidates,
                rrfK,
                candidateTopK);
        List<SearchTrace.FusedCandidate> fusedTraces = toFusedTraces(candidates);
        if (candidates.isEmpty()) {
            log.info("混合召回无候选，跳过 rerank");
            SearchTrace trace = new SearchTrace(
                    denseCandidates, keywordCandidates,
                    keywordOutcome.degraded(), keywordOutcome.error(),
                    fusedTraces, List.of(), List.of(),
                    denseRequest.topK(), keywordTopK, rrfK, candidateTopK,
                    elapsedMs(startNanos),
                    "混合召回无候选，跳过 rerank");
            return new SearchOutcome(List.of(), trace);
        }

        List<String> documents = candidates.stream()
                .map(candidate -> candidate.chunk().text())
                .toList();
        List<RerankItem> reranked = rerankClient.rerank(denseRequest.query(), documents, topN);
        if (reranked == null || reranked.isEmpty()) {
            SearchTrace trace = new SearchTrace(
                    denseCandidates, keywordCandidates,
                    keywordOutcome.degraded(), keywordOutcome.error(),
                    fusedTraces, List.of(), List.of(),
                    denseRequest.topK(), keywordTopK, rrfK, candidateTopK,
                    elapsedMs(startNanos),
                    "rerank 返回空结果");
            return new SearchOutcome(List.of(), trace);
        }

        List<RerankedChunk> results = new ArrayList<>();
        List<SearchTrace.RerankCandidate> rerankTraces = new ArrayList<>();
        Set<Integer> seen = new HashSet<>();
        int filteredOut = 0;
        int rerankRank = 1;
        int rerankOrder = 0;
        for (RerankItem item : reranked) {
            rerankOrder++;
            int index = item.index();
            if (index < 0 || index >= candidates.size()) {
                throw new RerankException("rerank 返回的 index 越界: " + index);
            }
            if (!seen.add(index)) {
                throw new RerankException("rerank 返回重复的 index: " + index);
            }
            RetrievedChunk chunk = candidates.get(index).chunk();
            boolean kept = false;
            String dropReason = null;
            if (results.size() >= topN) {
                dropReason = "超出 topN";
            } else if (item.relevanceScore() < minScore) {
                filteredOut++;
                dropReason = "低于 rerank.minScore";
            } else {
                results.add(new RerankedChunk(
                        chunk,
                        item.relevanceScore(),
                        index + 1,
                        rerankRank++));
                kept = true;
            }
            rerankTraces.add(new SearchTrace.RerankCandidate(
                    chunk.chunkId(), chunk.documentId(), chunk.versionId(), chunk.chunkIndex(),
                    chunk.text(), chunk.headingPath(),
                    item.relevanceScore(), index + 1, rerankOrder, kept, dropReason));
        }

        long elapsed = elapsedMs(startNanos);
        log.info("混合检索 + rerank 完成：denseTopK={}，dense={}，keywordTopK={}，keyword={}，"
                        + "融合候选上限={}，融合={}，精排保留={}，低于阈值 {} 丢弃，minScore={}，耗时 {} ms",
                denseRequest.topK(), denseCandidates.size(), keywordTopK, keywordCandidates.size(),
                candidateTopK, candidates.size(), results.size(), filteredOut, minScore, elapsed);
        SearchTrace trace = new SearchTrace(
                denseCandidates, keywordCandidates,
                keywordOutcome.degraded(), keywordOutcome.error(),
                fusedTraces, rerankTraces, List.copyOf(results),
                denseRequest.topK(), keywordTopK, rrfK, candidateTopK, elapsed, null);
        return new SearchOutcome(results, trace);
    }

    private List<SearchTrace.FusedCandidate> toFusedTraces(List<FusedCandidate> candidates) {
        List<SearchTrace.FusedCandidate> traces = new ArrayList<>(candidates.size());
        int rank = 1;
        for (FusedCandidate candidate : candidates) {
            RetrievedChunk chunk = candidate.chunk();
            traces.add(new SearchTrace.FusedCandidate(
                    chunk.chunkId(), chunk.documentId(), chunk.versionId(), chunk.chunkIndex(),
                    chunk.text(), chunk.headingPath(),
                    candidate.fusionScore(), candidate.denseRank(), candidate.keywordRank(), rank++));
        }
        return List.copyOf(traces);
    }

    private static long elapsedMs(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000;
    }

    private KeywordOutcome keywordSearch(RetrievalRequest request, int keywordTopK) {
        try {
            List<RetrievedChunk> candidates = keywordRetriever.search(
                    request.query(),
                    keywordTopK,
                    request.scope());
            return new KeywordOutcome(candidates == null ? List.of() : candidates, false, null);
        } catch (RuntimeException ex) {
            log.warn("关键词召回失败，降级为仅向量召回：{}", ex.getMessage());
            return new KeywordOutcome(List.of(), true, ex.getMessage());
        }
    }

    private record KeywordOutcome(List<RetrievedChunk> candidates, boolean degraded, String error) {
    }

    /**
     * RRF 融合：score = Σ 1/(rrfK + rank)，rank 从 1 开始；按融合分降序取前 limit 条。
     * 同一个 chunkId 只保留一条，优先保留 dense 分支的 RetrievedChunk（含 Qdrant pointId 与向量分）。
     */
    static List<FusedCandidate> fuse(
            List<RetrievedChunk> denseCandidates,
            List<RetrievedChunk> keywordCandidates,
            int rrfK,
            int limit) {
        if (rrfK <= 0) {
            throw new IllegalArgumentException("rrfK 必须大于 0");
        }
        if (limit <= 0) {
            throw new IllegalArgumentException("limit 必须大于 0");
        }
        Map<Long, Builder> byChunkId = new LinkedHashMap<>();
        if (denseCandidates != null) {
            int rank = 1;
            for (RetrievedChunk chunk : denseCandidates) {
                if (chunk == null) {
                    continue;
                }
                Builder builder = byChunkId.computeIfAbsent(
                        chunk.chunkId(), id -> new Builder(chunk));
                builder.addDense(rank++, rrfK);
            }
        }
        if (keywordCandidates != null) {
            int rank = 1;
            for (RetrievedChunk chunk : keywordCandidates) {
                if (chunk == null) {
                    continue;
                }
                Builder builder = byChunkId.computeIfAbsent(
                        chunk.chunkId(), id -> new Builder(chunk));
                builder.addKeyword(rank++, rrfK);
            }
        }
        List<FusedCandidate> fused = new ArrayList<>(byChunkId.size());
        for (Builder builder : byChunkId.values()) {
            fused.add(builder.build());
        }
        fused.sort(Comparator.comparingDouble(FusedCandidate::fusionScore).reversed()
                .thenComparingInt(candidate -> candidate.denseRank() == 0
                        ? Integer.MAX_VALUE : candidate.denseRank())
                .thenComparingInt(candidate -> candidate.keywordRank() == 0
                        ? Integer.MAX_VALUE : candidate.keywordRank())
                .thenComparingLong(candidate -> candidate.chunk().chunkId()));
        if (fused.size() > limit) {
            return List.copyOf(fused.subList(0, limit));
        }
        return List.copyOf(fused);
    }

    static final class Builder {
        private final RetrievedChunk chunk;
        private double fusionScore;
        private int denseRank;
        private int keywordRank;

        Builder(RetrievedChunk firstChunk) {
            this.chunk = firstChunk;
        }

        void addDense(int rank, int rrfK) {
            this.denseRank = rank;
            this.fusionScore += 1.0 / (rrfK + rank);
        }

        void addKeyword(int rank, int rrfK) {
            this.keywordRank = rank;
            this.fusionScore += 1.0 / (rrfK + rank);
        }

        FusedCandidate build() {
            return new FusedCandidate(chunk, fusionScore, denseRank, keywordRank);
        }
    }

    record FusedCandidate(
            RetrievedChunk chunk,
            double fusionScore,
            int denseRank,
            int keywordRank) {
    }
}
