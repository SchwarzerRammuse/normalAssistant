package com.normalassistant.retrieval;

/** 默认检索参数；后续 global/local runtime_config 可以在此基础上覆盖。 */
public record RetrievalOptions(
        int topK,
        double similarityThreshold,
        int keywordTopK,
        int rrfK) {

    public RetrievalOptions {
        if (topK <= 0) {
            throw new IllegalArgumentException("topK 必须大于 0");
        }
        if (Double.isNaN(similarityThreshold) || similarityThreshold < 0 || similarityThreshold > 1) {
            throw new IllegalArgumentException("similarityThreshold 必须在 [0, 1] 范围内");
        }
        if (keywordTopK <= 0) {
            throw new IllegalArgumentException("keywordTopK 必须大于 0");
        }
        if (rrfK <= 0) {
            throw new IllegalArgumentException("rrfK 必须大于 0");
        }
    }

    public RetrievalOptions(int topK, double similarityThreshold) {
        this(topK, similarityThreshold, 30, 60);
    }
}
