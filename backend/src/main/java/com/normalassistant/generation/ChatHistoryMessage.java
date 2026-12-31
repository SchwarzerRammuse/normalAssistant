package com.normalassistant.generation;

/** 送入短期记忆的一条历史消息。 */
public record ChatHistoryMessage(String role, String content) {

    public ChatHistoryMessage {
        if (!"user".equals(role) && !"assistant".equals(role)) {
            throw new IllegalArgumentException("role 必须是 user 或 assistant");
        }
        content = content == null ? "" : content;
    }
}
