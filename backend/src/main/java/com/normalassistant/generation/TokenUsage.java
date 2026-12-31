package com.normalassistant.generation;

/** 一次大模型调用消耗的 token，流式或同步响应未返回 usage 时用本地 tokenizer 估算。 */
public record TokenUsage(int promptTokens, int completionTokens, int totalTokens) {

    public static final TokenUsage ZERO = new TokenUsage(0, 0, 0);

    public TokenUsage {
        if (promptTokens < 0 || completionTokens < 0 || totalTokens < 0) {
            throw new IllegalArgumentException("token 用量不能小于 0");
        }
    }

    public static TokenUsage from(int promptTokens, int completionTokens, int totalTokens) {
        int prompt = Math.max(promptTokens, 0);
        int completion = Math.max(completionTokens, 0);
        int total = totalTokens > 0 ? totalTokens : prompt + completion;
        return new TokenUsage(prompt, completion, total);
    }
}
