package com.normalassistant.generation;

/** 一次生成使用的检索、rerank 与上下文预算参数。 */
public record GenerationParams(
        int denseTopK,
        double similarityThreshold,
        int keywordTopK,
        int rrfK,
        int candidateTopK,
        int rerankTopN,
        double rerankMinScore,
        int contextMaxTokens,
        int contextMaxChunks) {

    public GenerationParams {
        if (denseTopK <= 0 || denseTopK > 200) {
            throw new IllegalArgumentException("denseTopK 必须在 [1, 200] 范围内");
        }
        if (Double.isNaN(similarityThreshold) || similarityThreshold < 0 || similarityThreshold > 1) {
            throw new IllegalArgumentException("similarityThreshold 必须在 [0, 1] 范围内");
        }
        if (keywordTopK <= 0 || keywordTopK > 200) {
            throw new IllegalArgumentException("keywordTopK 必须在 [1, 200] 范围内");
        }
        if (rrfK <= 0 || rrfK > 1000) {
            throw new IllegalArgumentException("rrfK 必须在 [1, 1000] 范围内");
        }
        if (candidateTopK <= 0 || candidateTopK > 200) {
            throw new IllegalArgumentException("candidateTopK 必须在 [1, 200] 范围内");
        }
        if (rerankTopN <= 0 || rerankTopN > 100) {
            throw new IllegalArgumentException("rerankTopN 必须在 [1, 100] 范围内");
        }
        if (rerankTopN > candidateTopK) {
            throw new IllegalArgumentException("rerankTopN 不能大于 candidateTopK");
        }
        if (Double.isNaN(rerankMinScore) || rerankMinScore < 0 || rerankMinScore > 1) {
            throw new IllegalArgumentException("rerankMinScore 必须在 [0, 1] 范围内");
        }
        if (contextMaxTokens <= 0 || contextMaxTokens > 20000) {
            throw new IllegalArgumentException("contextMaxTokens 必须在 [1, 20000] 范围内");
        }
        if (contextMaxChunks <= 0 || contextMaxChunks > 20) {
            throw new IllegalArgumentException("contextMaxChunks 必须在 [1, 20] 范围内");
        }
    }
}
