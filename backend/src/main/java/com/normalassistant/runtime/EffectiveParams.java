package com.normalassistant.runtime;

import com.normalassistant.generation.ContextOptions;
import com.normalassistant.generation.GenerationParams;

/** 合并 application.yml 默认值、runtime_config global 与 conversation 覆盖后的有效参数（local 优先）。 */
public record EffectiveParams(
        int denseTopK,
        double similarityThreshold,
        int keywordTopK,
        int rrfK,
        int candidateTopK,
        int rerankTopN,
        double rerankMinScore,
        int contextMaxTokens,
        int contextMaxChunks,
        long userMaxTokens,
        long conversationMaxTokens) {

    public EffectiveParams {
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
        if (userMaxTokens < 0 || conversationMaxTokens < 0) {
            throw new IllegalArgumentException("token 配额不能小于 0");
        }
    }

    public static EffectiveParams defaults() {
        return new EffectiveParams(10, 0.0, 30, 60, 30, 5, 0.2, 2000, 5, 0, 0);
    }

    public GenerationParams toGenerationParams() {
        return new GenerationParams(
                denseTopK,
                similarityThreshold,
                keywordTopK,
                rrfK,
                candidateTopK,
                rerankTopN,
                rerankMinScore,
                contextMaxTokens,
                contextMaxChunks);
    }

    public ContextOptions toContextOptions() {
        return new ContextOptions(contextMaxTokens, contextMaxChunks);
    }
}
