package com.normalassistant.conversation;

import com.normalassistant.generation.ChatAnswer;

/** 一轮同步问答的结果：会话 ID、用户消息 ID、助手消息 ID 与完整回答。 */
public record ChatExchange(
        long conversationId,
        long userMessageId,
        long assistantMessageId,
        ChatAnswer answer) {

    public ChatExchange {
        if (answer == null) {
            throw new IllegalArgumentException("answer 不能为空");
        }
    }
}
