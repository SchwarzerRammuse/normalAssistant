package com.normalassistant.document.chunk;

/**
 * 文档切片参数。
 *
 * @param targetTokens  期望切片 token 目标（达到后，下一块触发换片）
 * @param maxTokens     单个切片硬上限
 * @param overlapTokens 相邻切片重叠 token 预算
 */
public record ChunkingOptions(int targetTokens, int maxTokens, int overlapTokens) {

    public ChunkingOptions {
        if (targetTokens <= 0 || maxTokens <= 0 || targetTokens > maxTokens) {
            throw new IllegalArgumentException("必须满足 0 < targetTokens <= maxTokens");
        }
        if (overlapTokens < 0 || overlapTokens >= maxTokens) {
            throw new IllegalArgumentException("必须满足 0 <= overlapTokens < maxTokens");
        }
    }

    public static ChunkingOptions defaults() {
        return new ChunkingOptions(350, 500, 60);
    }
}
