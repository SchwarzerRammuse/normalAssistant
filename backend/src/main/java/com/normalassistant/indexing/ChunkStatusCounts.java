package com.normalassistant.indexing;

/** 切片向量化状态统计。 */
public record ChunkStatusCounts(long total, long pending, long indexed, long failed, long archived) {
}
