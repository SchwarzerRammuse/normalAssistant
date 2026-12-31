package com.normalassistant.rerank;

/** 检索流水线的 rerank 参数：先粗召回 candidateTopK 条，再精排并过滤最低分，最多保留 topN 条。 */
public record RerankOptions(int candidateTopK, int topN, double minScore) {

    public RerankOptions {
        if (candidateTopK <= 0) {
            throw new IllegalArgumentException("candidateTopK 必须大于 0");
        }
        if (topN <= 0) {
            throw new IllegalArgumentException("topN 必须大于 0");
        }
        if (topN > candidateTopK) {
            throw new IllegalArgumentException("topN 不能大于 candidateTopK");
        }
        if (Double.isNaN(minScore) || minScore < 0 || minScore > 1) {
            throw new IllegalArgumentException("minScore 必须在 [0, 1] 范围内");
        }
    }

    /** 兼容旧调用：不启用最低分过滤。 */
    public RerankOptions(int candidateTopK, int topN) {
        this(candidateTopK, topN, 0.0);
    }
}
