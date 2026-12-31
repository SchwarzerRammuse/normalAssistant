package com.normalassistant.generation;

/** 送入大模型的上下文预算：最多多少 token、最多多少切片。 */
public record ContextOptions(int maxTokens, int maxChunks) {

    public ContextOptions {
        if (maxTokens <= 0 || maxTokens > 20000) {
            throw new IllegalArgumentException("maxTokens 必须在 [1, 20000] 范围内");
        }
        if (maxChunks <= 0 || maxChunks > 20) {
            throw new IllegalArgumentException("maxChunks 必须在 [1, 20] 范围内");
        }
    }

    public static ContextOptions defaults() {
        return new ContextOptions(2000, 5);
    }
}
