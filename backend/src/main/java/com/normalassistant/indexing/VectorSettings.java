package com.normalassistant.indexing;

import java.time.LocalDateTime;

/** 向量索引 HNSW 参数。 */
public record VectorSettings(
        int m,
        int efConstruct,
        int efSearch,
        LocalDateTime updatedAt,
        String note) {
}
