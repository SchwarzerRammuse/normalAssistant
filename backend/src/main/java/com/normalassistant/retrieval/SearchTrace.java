package com.normalassistant.retrieval;

import java.util.List;

/** 一次混合检索的完整中间数据，用于管理端检索调试与后续会话级 debug。 */
public record SearchTrace(
        List<RetrievedChunk> denseCandidates,
        List<RetrievedChunk> keywordCandidates,
        boolean keywordDegraded,
        String keywordError,
        List<FusedCandidate> fusedCandidates,
        List<RerankCandidate> rerankCandidates,
        List<RerankedChunk> finalCandidates,
        int denseTopK,
        int keywordTopK,
        int rrfK,
        int candidateTopK,
        long elapsedMs,
        String skipReason) {

    public SearchTrace {
        denseCandidates = denseCandidates == null ? List.of() : List.copyOf(denseCandidates);
        keywordCandidates = keywordCandidates == null ? List.of() : List.copyOf(keywordCandidates);
        fusedCandidates = fusedCandidates == null ? List.of() : List.copyOf(fusedCandidates);
        rerankCandidates = rerankCandidates == null ? List.of() : List.copyOf(rerankCandidates);
        finalCandidates = finalCandidates == null ? List.of() : List.copyOf(finalCandidates);
    }

    public record FusedCandidate(
            long chunkId,
            long documentId,
            long versionId,
            int chunkIndex,
            String text,
            String headingPath,
            double fusionScore,
            int denseRank,
            int keywordRank,
            int coarseRank) {
    }

    public record RerankCandidate(
            long chunkId,
            long documentId,
            long versionId,
            int chunkIndex,
            String text,
            String headingPath,
            double rerankScore,
            int coarseRank,
            int rerankOrder,
            boolean kept,
            String dropReason) {
    }
}
