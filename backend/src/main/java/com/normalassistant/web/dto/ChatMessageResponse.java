package com.normalassistant.web.dto;

import java.time.LocalDateTime;
import java.util.List;

import com.normalassistant.conversation.ChatMessageRecord;
import com.normalassistant.debug.DebugTrace;
import com.normalassistant.generation.Citation;
import com.normalassistant.generation.TokenUsage;

/** 单条聊天记录响应；普通用户保留引用，但 debugTrace 会被脱敏为 null。 */
public record ChatMessageResponse(
        long id,
        String role,
        String content,
        List<Citation> citations,
        TokenUsage usage,
        String model,
        Integer latencyMs,
        LocalDateTime createdAt,
        DebugTrace debugTrace) {

    public static ChatMessageResponse from(ChatMessageRecord record) {
        return new ChatMessageResponse(
                record.id(),
                record.role(),
                record.content(),
                record.citations(),
                record.usage(),
                record.model(),
                record.latencyMs(),
                record.createdAt(),
                record.debugTrace());
    }
}
