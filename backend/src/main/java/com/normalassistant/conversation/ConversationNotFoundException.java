package com.normalassistant.conversation;

/** 会话不存在，或不属于当前用户（统一按 404 处理，避免泄露他人会话是否存在）。 */
public class ConversationNotFoundException extends RuntimeException {

    public ConversationNotFoundException(String message) {
        super(message);
    }
}
