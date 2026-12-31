package com.normalassistant.conversation;

import java.util.List;
import java.util.Optional;

import com.normalassistant.debug.DebugTrace;
import com.normalassistant.generation.Citation;
import com.normalassistant.generation.TokenUsage;

/** conversation / chat_message 持久化操作。 */
public interface ConversationRepository {

    long createConversation(long userId, String title);

    Optional<ConversationRecord> findConversation(long conversationId);

    List<ConversationRecord> listConversationsByUser(long userId);

    /** 管理端查询全部用户会话；userId 为空时返回全部。 */
    List<ConversationRecord> listAllConversations(Long userId);

    void touchConversation(long conversationId);

    void setTitleIfBlank(long conversationId, String title);

    void updateTitle(long conversationId, String title);

    void updateDebugEnabled(long conversationId, boolean enabled);

    void deleteConversation(long conversationId);

    long sumTokensByConversation(long conversationId);

    long sumTokensByUser(long userId);

    long insertUserMessage(long conversationId, String content);

    long insertAssistantMessage(
            long conversationId,
            String content,
            List<Citation> citations,
            TokenUsage usage,
            String model,
            long latencyMs,
            DebugTrace debugTrace);

    List<ChatMessageRecord> listMessages(long conversationId);

    /** 按时间正序返回最近 limit 条消息（内部先倒序查询再反转）。 */
    List<ChatMessageRecord> listRecentMessages(long conversationId, int limit);
}
