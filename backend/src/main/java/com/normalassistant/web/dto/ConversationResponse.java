package com.normalassistant.web.dto;

import java.time.LocalDateTime;

import com.normalassistant.conversation.ConversationRecord;

/** 会话列表/详情响应。 */
public record ConversationResponse(
        long id,
        long userId,
        String title,
        boolean debugEnabled,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {

    public static ConversationResponse from(ConversationRecord record) {
        return new ConversationResponse(
                record.id(),
                record.userId(),
                record.title(),
                record.debugEnabled(),
                record.createdAt(),
                record.updatedAt());
    }
}
