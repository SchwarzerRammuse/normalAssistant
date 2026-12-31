package com.normalassistant.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.normalassistant.conversation.ChatExchange;
import com.normalassistant.debug.DebugTrace;
import com.normalassistant.generation.ChatAnswer;
import com.normalassistant.generation.Citation;
import com.normalassistant.generation.TokenUsage;
import com.normalassistant.web.dto.ChatMessageResponse;

class ChatResponseSanitizerTest {

    private static final Citation CITATION = new Citation(
            1, 101L, 3L, 7L, "星云项目运维手册", 3, 2,
            "二、灰度发布流程", 4, 6, "灰度发布第一批切流 5%。", 0.7, 0.95);

    private static final DebugTrace TRACE = new DebugTrace(
            new DebugTrace.RequestInfo("问题", "normal：PUBLIC", 0,
                    10, 0.0, 30, 60, 30, 5, 0.2, 2000, 5),
            new DebugTrace.RetrievalInfo(List.of(), List.of(), false, null,
                    List.of(), List.of(), List.of(), List.of(), null, 3),
            new DebugTrace.PromptInfo("sys", "user", "", 0, 0, "", 0),
            new DebugTrace.GenerationInfo("deepseek-chat", 10, 5, 15, 100, true));

    @Test
    void normalUserKeepsCitationsButLosesDebugTrace() {
        ChatAnswer answer = new ChatAnswer(
                "切流 5% [1]。", List.of(CITATION), new TokenUsage(10, 5, 15),
                "deepseek-chat", 100, true, TRACE);

        ChatAnswer sanitized = ChatResponseSanitizer.sanitize(answer, false);

        assertThat(sanitized.answer()).isEqualTo("切流 5% [1]。");
        assertThat(sanitized.citations()).containsExactly(CITATION);
        assertThat(sanitized.debugTrace()).isNull();

        ChatExchange exchange = new ChatExchange(1L, 2L, 3L, answer);
        ChatExchange sanitizedExchange = ChatResponseSanitizer.sanitize(exchange, false);
        assertThat(sanitizedExchange.answer().citations()).containsExactly(CITATION);
        assertThat(sanitizedExchange.answer().debugTrace()).isNull();

        ChatMessageResponse message = new ChatMessageResponse(
                3L, "assistant", "切流 5% [1]。", List.of(CITATION),
                new TokenUsage(10, 5, 15), "deepseek-chat", 100, LocalDateTime.now(), TRACE);
        ChatMessageResponse sanitizedMessage = ChatResponseSanitizer.sanitize(message, false);
        assertThat(sanitizedMessage.content()).isEqualTo("切流 5% [1]。");
        assertThat(sanitizedMessage.citations()).containsExactly(CITATION);
        assertThat(sanitizedMessage.debugTrace()).isNull();
    }

    @Test
    void adminKeepsDebugTrace() {
        ChatAnswer answer = new ChatAnswer(
                "切流 5% [1]。", List.of(CITATION), new TokenUsage(10, 5, 15),
                "deepseek-chat", 100, true, TRACE);

        ChatAnswer sanitized = ChatResponseSanitizer.sanitize(answer, true);
        assertThat(sanitized.debugTrace()).isEqualTo(TRACE);
    }
}
