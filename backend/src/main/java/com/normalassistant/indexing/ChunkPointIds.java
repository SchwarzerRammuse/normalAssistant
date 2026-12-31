package com.normalassistant.indexing;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * 由 chunk.id 生成确定性的 Qdrant point id。
 *
 * <p>Spring AI 的 QdrantVectorStore 内部使用 UUID.fromString(document.getId())，
 * 所以 Qdrant point id 必须是 UUID。使用名称 UUID（v3）保证同一 chunk 重试向量化时
 * 覆盖同一个 point，不会产生重复向量。</p>
 */
public final class ChunkPointIds {

    private static final String PREFIX = "normal-assistant-chunk:";

    private ChunkPointIds() {
    }

    public static String forChunk(long chunkId) {
        return UUID.nameUUIDFromBytes((PREFIX + chunkId).getBytes(StandardCharsets.UTF_8)).toString();
    }
}
