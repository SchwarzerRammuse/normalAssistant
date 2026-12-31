package com.normalassistant.web;

import java.util.List;

import com.normalassistant.conversation.ChatExchange;
import com.normalassistant.generation.ChatAnswer;
import com.normalassistant.web.dto.ChatMessageResponse;

/**
 * 聊天响应脱敏：知识问答场景普通用户需要看到引用来源，因此保留引用列表与回答中的 [1]/[2] 标记，
 * 只剥离会话级 debugTrace；管理员原样返回用于核对调试链路。
 */
public final class ChatResponseSanitizer {

    private ChatResponseSanitizer() {
    }

    public static ChatAnswer sanitize(ChatAnswer answer, boolean admin) {
        if (answer == null || admin) {
            return answer;
        }
        return new ChatAnswer(
                answer.answer(),
                answer.citations(),
                answer.usage(),
                answer.model(),
                answer.latencyMs(),
                answer.answered(),
                null);
    }

    public static ChatExchange sanitize(ChatExchange exchange, boolean admin) {
        if (exchange == null || admin) {
            return exchange;
        }
        return new ChatExchange(
                exchange.conversationId(),
                exchange.userMessageId(),
                exchange.assistantMessageId(),
                sanitize(exchange.answer(), false));
    }

    public static ChatMessageResponse sanitize(ChatMessageResponse message, boolean admin) {
        if (message == null || admin) {
            return message;
        }
        return new ChatMessageResponse(
                message.id(),
                message.role(),
                message.content(),
                message.citations() == null ? List.of() : message.citations(),
                message.usage(),
                message.model(),
                message.latencyMs(),
                message.createdAt(),
                null);
    }
}
