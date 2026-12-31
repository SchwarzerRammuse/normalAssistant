package com.normalassistant.indexing;

/** 一次版本向量化任务的结果。 */
public record VectorIndexResult(long versionId, int indexedCount) {
}
