package com.normalassistant.retrieval;

/** 经过 rerank 精排后的切片，同时保留粗召回排名和重排排名，方便评测与调试。 */
public record RerankedChunk(
        RetrievedChunk chunk,
        double rerankScore,
        int vectorRank,
        int rerankRank) {

    public RerankedChunk {
        if (chunk == null) {
            throw new IllegalArgumentException("chunk 不能为空");
        }
        if (!Double.isFinite(rerankScore)) {
            throw new IllegalArgumentException("rerankScore 必须是有限数字");
        }
        if (vectorRank <= 0 || rerankRank <= 0) {
            throw new IllegalArgumentException("rank 必须从 1 开始");
        }
    }
}
