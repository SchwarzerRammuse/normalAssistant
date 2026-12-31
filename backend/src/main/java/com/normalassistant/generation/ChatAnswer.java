package com.normalassistant.generation;

import java.util.List;

import com.normalassistant.debug.DebugTrace;

/** 一次问答生成的结果，包含正文、引用快照、token 用量和可选调试链路。 */
public record ChatAnswer(
        String answer,
        List<Citation> citations,
        TokenUsage usage,
        String model,
        long latencyMs,
        boolean answered,
        DebugTrace debugTrace) {

    public ChatAnswer {
        answer = answer == null ? "" : answer;
        citations = citations == null ? List.of() : List.copyOf(citations);
        usage = usage == null ? TokenUsage.ZERO : usage;
        model = model == null || model.isBlank() ? "unknown" : model;
        if (latencyMs < 0) {
            latencyMs = 0;
        }
    }
}
