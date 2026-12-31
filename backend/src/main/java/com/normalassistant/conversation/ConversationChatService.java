package com.normalassistant.conversation;

import java.util.List;
import java.util.Objects;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.normalassistant.generation.AnswerGenerator;
import com.normalassistant.generation.ChatAnswer;
import com.normalassistant.generation.ChatHistoryMessage;
import com.normalassistant.generation.ChatStreamEvent;
import com.normalassistant.memory.MemoryOptions;
import com.normalassistant.retrieval.DocumentAccessScope;
import com.normalassistant.runtime.EffectiveParams;
import com.normalassistant.runtime.RuntimeParamProvider;

import reactor.core.publisher.Flux;
import reactor.core.scheduler.Schedulers;

/**
 * 面向会话的问答服务：负责会话创建、归属校验、token 配额检查、每轮消息落库，再委托生成服务调用 RAG。
 *
 * <p>外部 LLM 调用和流式输出不包在数据库事务里，避免长事务占连接；
 * 用户消息先落库，助手回答完成后再写入回答、引用、用量和可选 debug 链路，并刷新会话更新时间。</p>
 */
@Service
public class ConversationChatService {

    private static final Logger log = LoggerFactory.getLogger(ConversationChatService.class);

    private static final int MAX_TITLE_LENGTH = 128;
    private static final int MAX_QUESTION_LENGTH = 4000;

    private final ConversationRepository repository;
    private final AnswerGenerator answerGenerator;
    private final RuntimeParamProvider runtimeParams;
    private final MemoryOptions memoryOptions;

    public ConversationChatService(
            ConversationRepository repository,
            AnswerGenerator answerGenerator,
            RuntimeParamProvider runtimeParams,
            MemoryOptions memoryOptions) {
        this.repository = Objects.requireNonNull(repository, "repository 不能为空");
        this.answerGenerator = Objects.requireNonNull(answerGenerator, "answerGenerator 不能为空");
        this.runtimeParams = Objects.requireNonNull(runtimeParams, "runtimeParams 不能为空");
        this.memoryOptions = Objects.requireNonNull(memoryOptions, "memoryOptions 不能为空");
    }

    public long createConversation(long userId, String title) {
        if (userId <= 0) {
            throw new IllegalArgumentException("userId 必须大于 0");
        }
        return repository.createConversation(userId, blankToNull(truncate(title, MAX_TITLE_LENGTH)));
    }

    public ConversationRecord getConversation(long conversationId) {
        return loadConversation(conversationId);
    }

    /** 普通用户只能访问自己的会话；不存在或不属于当前用户都按 404 处理，避免泄露他人会话是否存在。 */
    public ConversationRecord getOwnedConversation(long conversationId, long userId) {
        if (userId <= 0) {
            throw new IllegalArgumentException("userId 必须大于 0");
        }
        ConversationRecord conversation = loadConversation(conversationId);
        if (conversation.userId() != userId) {
            throw new ConversationNotFoundException("会话不存在: " + conversationId);
        }
        return conversation;
    }

    public List<ConversationRecord> listConversations(long userId) {
        if (userId <= 0) {
            throw new IllegalArgumentException("userId 必须大于 0");
        }
        return repository.listConversationsByUser(userId);
    }

    /** 管理端：查看全部用户会话，可按 userId 过滤。 */
    public List<ConversationRecord> listAllConversations(Long userId) {
        if (userId != null && userId <= 0) {
            throw new IllegalArgumentException("userId 必须大于 0");
        }
        return repository.listAllConversations(userId);
    }

    public List<ChatMessageRecord> listMessages(long conversationId) {
        loadConversation(conversationId);
        return repository.listMessages(conversationId);
    }

    public List<ChatMessageRecord> listMessagesForUser(long conversationId, long userId) {
        getOwnedConversation(conversationId, userId);
        return repository.listMessages(conversationId);
    }

    public ConversationRecord renameConversation(long conversationId, long userId, String title) {
        getOwnedConversation(conversationId, userId);
        String normalizedTitle = validateTitle(title);
        repository.updateTitle(conversationId, normalizedTitle);
        return loadConversation(conversationId);
    }

    public ConversationRecord setDebugEnabled(long conversationId, long userId, boolean enabled) {
        getOwnedConversation(conversationId, userId);
        return setDebugEnabledInternal(conversationId, enabled);
    }

    /** 管理端：可切换任意用户会话的 debug 开关。 */
    public ConversationRecord setDebugEnabledAsAdmin(long conversationId, boolean enabled) {
        loadConversation(conversationId);
        return setDebugEnabledInternal(conversationId, enabled);
    }

    private ConversationRecord setDebugEnabledInternal(long conversationId, boolean enabled) {
        repository.updateDebugEnabled(conversationId, enabled);
        return loadConversation(conversationId);
    }

    public void deleteConversation(long conversationId, long userId) {
        getOwnedConversation(conversationId, userId);
        repository.deleteConversation(conversationId);
    }

    /** 同步一轮问答并落库；admin 为 true 时检索范围为全部文档（且允许采集 debug）。 */
    public ChatExchange askForUser(long conversationId, long userId, String question, boolean admin) {
        String trimmedQuestion = validateQuestion(question);
        ConversationRecord conversation = getOwnedConversation(conversationId, userId);
        return askInternal(conversation, trimmedQuestion, admin);
    }

    /** 流式一轮问答：用户消息先落库，流结束后再把最终回答、引用、用量和 debug 链路落库。 */
    public Flux<ConversationStreamEvent> streamForUser(
            long conversationId, long userId, String question, boolean admin) {
        String trimmedQuestion = validateQuestion(question);
        ConversationRecord conversation = getOwnedConversation(conversationId, userId);
        return streamInternal(conversation, trimmedQuestion, admin);
    }

    private ChatExchange askInternal(ConversationRecord conversation, String question, boolean admin) {
        EffectiveParams params = runtimeParams.resolve(conversation.id());
        checkQuota(conversation, params);
        List<ChatHistoryMessage> history = loadRecentHistory(conversation);
        long userMessageId = persistUserMessage(conversation, question);
        boolean debug = admin && conversation.debugEnabled();
        DocumentAccessScope scope = admin
                ? DocumentAccessScope.admin(conversation.userId())
                : DocumentAccessScope.normal(conversation.userId());

        ChatAnswer answer = answerGenerator.answer(
                question, scope, params.toGenerationParams(), history, debug);
        long assistantMessageId = persistAssistantMessage(conversation.id(), answer);
        log.info("会话 {} 问答落库：userMessageId={}，assistantMessageId={}，answered={}，totalTokens={}",
                conversation.id(), userMessageId, assistantMessageId,
                answer.answered(), answer.usage().totalTokens());
        return new ChatExchange(conversation.id(), userMessageId, assistantMessageId, answer);
    }

    private Flux<ConversationStreamEvent> streamInternal(
            ConversationRecord conversation, String question, boolean admin) {
        EffectiveParams params = runtimeParams.resolve(conversation.id());
        checkQuota(conversation, params);
        List<ChatHistoryMessage> history = loadRecentHistory(conversation);
        long userMessageId = persistUserMessage(conversation, question);
        boolean debug = admin && conversation.debugEnabled();
        DocumentAccessScope scope = admin
                ? DocumentAccessScope.admin(conversation.userId())
                : DocumentAccessScope.normal(conversation.userId());

        return answerGenerator
                .stream(question, scope, params.toGenerationParams(), history, debug)
                // 流结束时要执行 JDBC 写库，切到 boundedElastic，避免占用 Reactor/NIO 线程
                .publishOn(Schedulers.boundedElastic())
                .map(event -> mapStreamEvent(conversation.id(), userMessageId, event));
    }

    /**
     * 读取当前问题落库之前的最近历史消息（最多 maxTurns 轮 = maxTurns*2 条），按时间正序。
     * 只带 role=user/assistant 且正文非空的消息；当前问题本身不放进历史。
     */
    private List<ChatHistoryMessage> loadRecentHistory(ConversationRecord conversation) {
        int limit = memoryOptions.maxTurns() * 2;
        List<ChatMessageRecord> recent = repository.listRecentMessages(conversation.id(), limit);
        if (recent == null || recent.isEmpty()) {
            return List.of();
        }
        return recent.stream()
                .filter(Objects::nonNull)
                .filter(message -> "user".equals(message.role()) || "assistant".equals(message.role()))
                .filter(message -> message.content() != null && !message.content().isBlank())
                .map(message -> new ChatHistoryMessage(message.role(), message.content()))
                .toList();
    }

    private void checkQuota(ConversationRecord conversation, EffectiveParams params) {
        if (params.userMaxTokens() > 0) {
            long used = repository.sumTokensByUser(conversation.userId());
            if (used >= params.userMaxTokens()) {
                throw new TokenQuotaExceededException(
                        "当前用户累计 token 用量已达上限（" + used + "/" + params.userMaxTokens() + "）");
            }
        }
        if (params.conversationMaxTokens() > 0) {
            long used = repository.sumTokensByConversation(conversation.id());
            if (used >= params.conversationMaxTokens()) {
                throw new TokenQuotaExceededException(
                        "当前会话累计 token 用量已达上限（" + used + "/" + params.conversationMaxTokens() + "）");
            }
        }
    }

    private ConversationStreamEvent mapStreamEvent(
            long conversationId, long userMessageId, ChatStreamEvent event) {
        if (event instanceof ChatStreamEvent.Delta delta) {
            return new ConversationStreamEvent.Delta(delta.text());
        }
        ChatStreamEvent.Done done = (ChatStreamEvent.Done) event;
        ChatAnswer answer = done.answer();
        long assistantMessageId = persistAssistantMessage(conversationId, answer);
        log.info("会话 {} 流式问答落库：userMessageId={}，assistantMessageId={}，answered={}，totalTokens={}",
                conversationId, userMessageId, assistantMessageId,
                answer.answered(), answer.usage().totalTokens());
        return new ConversationStreamEvent.Done(
                new ChatExchange(conversationId, userMessageId, assistantMessageId, answer));
    }

    private long persistUserMessage(ConversationRecord conversation, String question) {
        long messageId = repository.insertUserMessage(conversation.id(), question);
        if (conversation.title() == null || conversation.title().isBlank()) {
            repository.setTitleIfBlank(conversation.id(), truncate(question, MAX_TITLE_LENGTH));
        }
        return messageId;
    }

    private long persistAssistantMessage(long conversationId, ChatAnswer answer) {
        long messageId = repository.insertAssistantMessage(
                conversationId,
                answer.answer(),
                answer.citations(),
                answer.usage(),
                answer.model(),
                answer.latencyMs(),
                answer.debugTrace());
        repository.touchConversation(conversationId);
        return messageId;
    }

    private ConversationRecord loadConversation(long conversationId) {
        if (conversationId <= 0) {
            throw new IllegalArgumentException("conversationId 必须大于 0");
        }
        return repository.findConversation(conversationId)
                .orElseThrow(() -> new ConversationNotFoundException("会话不存在: " + conversationId));
    }

    private static String validateQuestion(String question) {
        if (question == null || question.isBlank()) {
            throw new IllegalArgumentException("question 不能为空");
        }
        String trimmed = question.strip();
        if (trimmed.length() > MAX_QUESTION_LENGTH) {
            throw new IllegalArgumentException("问题长度不能超过 " + MAX_QUESTION_LENGTH + " 字符");
        }
        return trimmed;
    }

    private static String validateTitle(String title) {
        if (title == null || title.isBlank()) {
            throw new IllegalArgumentException("会话标题不能为空");
        }
        return truncate(title, MAX_TITLE_LENGTH);
    }

    private static String truncate(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.length() <= maxLength) {
            return trimmed;
        }
        return trimmed.substring(0, maxLength);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
