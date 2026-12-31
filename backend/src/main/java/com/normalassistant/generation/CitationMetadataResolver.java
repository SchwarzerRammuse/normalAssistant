package com.normalassistant.generation;

/** 根据文档、版本、切片 ID 解析引用快照元数据。 */
@FunctionalInterface
public interface CitationMetadataResolver {

    CitationMetadata resolve(long documentId, long versionId, long chunkId);
}
