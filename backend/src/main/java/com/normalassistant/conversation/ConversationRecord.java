package com.normalassistant.conversation;

import java.time.LocalDateTime;

/** MySQL 中 conversation 表的一行；debugEnabled 为会话级调试开关（仅管理员可切换）。 */
public record ConversationRecord(
        long id,
        long userId,
        String title,
        boolean debugEnabled,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {
}
