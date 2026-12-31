package com.normalassistant.conversation;

import java.time.LocalDateTime;
import java.util.List;

import com.normalassistant.debug.DebugTrace;
import com.normalassistant.generation.Citation;
import com.normalassistant.generation.TokenUsage;

/** MySQL 中 chat_message 表的一行，引用/调试链路在数据库里以 JSON 保存。 */
public record ChatMessageRecord(
        long id,
        long conversationId,
        String role,
        String content,
        List<Citation> citations,
        TokenUsage usage,
        String model,
        Integer latencyMs,
        LocalDateTime createdAt,
        DebugTrace debugTrace) {

    public ChatMessageRecord {
        citations = citations == null ? List.of() : List.copyOf(citations);
        usage = usage == null ? TokenUsage.ZERO : usage;
    }
}
