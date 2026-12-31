package com.normalassistant.retrieval;

/** 向量召回或关键词召回返回的切片候选。 */
public record RetrievedChunk(
        String pointId,
        long chunkId,
        long documentId,
        long versionId,
        int chunkIndex,
        String text,
        int tokenCount,
        String headingPath,
        String visibility,
        long ownerUserId,
        double score) {

    public RetrievedChunk {
        headingPath = headingPath == null ? "" : headingPath;
        visibility = visibility == null ? "PUBLIC" : visibility;
    }
}
