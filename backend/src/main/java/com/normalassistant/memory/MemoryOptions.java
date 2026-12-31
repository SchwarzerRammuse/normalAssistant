package com.normalassistant.memory;

/** 短期记忆参数：最近多少轮对话、最多占用多少 token。 */
public record MemoryOptions(int maxTurns, int maxTokens) {

    public MemoryOptions {
        if (maxTurns <= 0 || maxTurns > 50) {
            throw new IllegalArgumentException("maxTurns 必须在 [1, 50] 范围内");
        }
        if (maxTokens <= 0 || maxTokens > 20000) {
            throw new IllegalArgumentException("maxTokens 必须在 [1, 20000] 范围内");
        }
    }

    public static MemoryOptions defaults() {
        return new MemoryOptions(6, 1200);
    }
}
