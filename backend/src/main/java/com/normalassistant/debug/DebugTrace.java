package com.normalassistant.debug;

import java.util.List;

/**
 * 会话级调试链路：记录一次聊天请求从参数解析、混合检索、rerank、上下文组装到 prompt 与生成的完整数据。
 * 只在会话开启 debugEnabled 且请求来自管理员时采集并持久化，普通用户响应始终剥离。
 */
public record DebugTrace(
        RequestInfo request,
        RetrievalInfo retrieval,
        PromptInfo prompt,
        GenerationInfo generation) {

    public record RequestInfo(
            String question,
            String accessScope,
            int historyCount,
            Integer denseTopK,
            Double similarityThreshold,
            Integer keywordTopK,
            Integer rrfK,
            Integer candidateTopK,
            Integer rerankTopN,
            Double rerankMinScore,
            Integer contextMaxTokens,
            Integer contextMaxChunks) {
    }

    public record RetrievalInfo(
            List<ChunkInfo> denseCandidates,
            List<ChunkInfo> keywordCandidates,
            boolean keywordDegraded,
            String keywordError,
            List<FusedInfo> fusedCandidates,
            List<RerankInfo> rerankCandidates,
            List<RerankInfo> finalCandidates,
            List<ContextInfo> contextCandidates,
            String skipReason,
            long elapsedMs) {
        public RetrievalInfo {
            denseCandidates = denseCandidates == null ? List.of() : List.copyOf(denseCandidates);
            keywordCandidates = keywordCandidates == null ? List.of() : List.copyOf(keywordCandidates);
            fusedCandidates = fusedCandidates == null ? List.of() : List.copyOf(fusedCandidates);
            rerankCandidates = rerankCandidates == null ? List.of() : List.copyOf(rerankCandidates);
            finalCandidates = finalCandidates == null ? List.of() : List.copyOf(finalCandidates);
            contextCandidates = contextCandidates == null ? List.of() : List.copyOf(contextCandidates);
        }
    }

    public record ChunkInfo(
            long chunkId,
            long documentId,
            long versionId,
            int chunkIndex,
            String text,
            String headingPath,
            double score) {
        public ChunkInfo {
            headingPath = headingPath == null ? "" : headingPath;
            text = text == null ? "" : text;
        }
    }

    public record FusedInfo(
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
        public FusedInfo {
            headingPath = headingPath == null ? "" : headingPath;
            text = text == null ? "" : text;
        }
    }

    public record RerankInfo(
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
        public RerankInfo {
            headingPath = headingPath == null ? "" : headingPath;
            text = text == null ? "" : text;
        }
    }

    public record ContextInfo(
            int citationIndex,
            long chunkId,
            long documentId,
            long versionId,
            String documentTitle,
            int versionNo,
            int chunkIndex,
            String text,
            String headingPath,
            double retrievalScore,
            double rerankScore) {
        public ContextInfo {
            headingPath = headingPath == null ? "" : headingPath;
            text = text == null ? "" : text;
        }
    }

    public record PromptInfo(
            String systemPrompt,
            String userPrompt,
            String contextText,
            int contextTokens,
            int citationCount,
            String historyText,
            int historyCount) {
    }

    public record GenerationInfo(
            String model,
            int promptTokens,
            int completionTokens,
            int totalTokens,
            long latencyMs,
            boolean answered) {
    }
}
