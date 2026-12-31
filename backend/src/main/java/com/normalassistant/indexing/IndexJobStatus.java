package com.normalassistant.indexing;

import java.time.LocalDateTime;

/** 某个文档版本的异步向量化任务状态。 */
public record IndexJobStatus(
        long versionId,
        String state,
        Long processed,
        Integer expected,
        String errorMessage,
        LocalDateTime startedAt,
        LocalDateTime finishedAt,
        ChunkStatusCounts counts) {
}
