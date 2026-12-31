package com.normalassistant.retrieval;

/** 一次召回请求：查询文本、粗召回参数与文档可见范围。 */
public record RetrievalRequest(
        String query,
        int topK,
        double similarityThreshold,
        DocumentAccessScope scope) {

    public RetrievalRequest {
        if (query == null || query.isBlank()) {
            throw new IllegalArgumentException("检索 query 不能为空");
        }
        query = query.strip();
        if (topK <= 0) {
            throw new IllegalArgumentException("topK 必须大于 0");
        }
        if (Double.isNaN(similarityThreshold) || similarityThreshold < 0 || similarityThreshold > 1) {
            throw new IllegalArgumentException("similarityThreshold 必须在 [0, 1] 范围内");
        }
        if (scope == null) {
            throw new IllegalArgumentException("scope 不能为空");
        }
    }
}
