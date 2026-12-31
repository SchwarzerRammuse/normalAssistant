package com.normalassistant.conversation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.normalassistant.debug.DebugTrace;
import com.normalassistant.generation.AnswerGenerator;
import com.normalassistant.generation.ChatAnswer;
import com.normalassistant.generation.ChatHistoryMessage;
import com.normalassistant.generation.ChatStreamEvent;
import com.normalassistant.generation.Citation;
import com.normalassistant.generation.GenerationParams;
import com.normalassistant.generation.TokenUsage;
import com.normalassistant.memory.MemoryOptions;
import com.normalassistant.retrieval.DocumentAccessScope;
import com.normalassistant.runtime.EffectiveParams;

import reactor.core.publisher.Flux;

class ConversationChatServiceTest {

    private static final Citation CITATION = new Citation(
            1, 101L, 3L, 7L, "星云项目运维手册", 3, 2,
            "二、灰度发布流程", 4, 6, "灰度发布第一批切流 5%。", 0.7, 0.95);

    private static final ChatAnswer SAMPLE_ANSWER = new ChatAnswer(
            "第一批切流 5% [1]。", List.of(CITATION), new TokenUsage(100, 20, 120),
            "deepseek-chat", 234, true, null);

    private static final DebugTrace TRACE = new DebugTrace(
            new DebugTrace.RequestInfo("调试问题", "normal：PUBLIC", 0,
                    10, 0.0, 30, 60, 30, 5, 0.2, 2000, 5),
            new DebugTrace.RetrievalInfo(List.of(), List.of(), false, null,
                    List.of(), List.of(), List.of(), List.of(), null, 3),
            new DebugTrace.PromptInfo("sys", "user", "", 0, 0, "", 0),
            new DebugTrace.GenerationInfo("deepseek-chat", 10, 5, 15, 100, true));

    @Test
    void shouldCreateConversationAutoTitleAndPersistExchange() {
        InMemoryConversationRepository repository = new InMemoryConversationRepository();
        FakeAnswerGenerator generator = new FakeAnswerGenerator(SAMPLE_ANSWER);
        ConversationChatService service = service(repository, generator, EffectiveParams.defaults());

        long conversationId = service.createConversation(5L, "   ");
        ChatExchange exchange = service.askForUser(conversationId, 5L, "  灰度发布切流多少？ ", false);

        ConversationRecord conversation = service.getOwnedConversation(conversationId, 5L);
        assertThat(conversation.title()).isEqualTo("灰度发布切流多少？");
        assertThat(exchange.conversationId()).isEqualTo(conversationId);
        assertThat(exchange.answer()).isEqualTo(SAMPLE_ANSWER);
        assertThat(generator.lastQuestion).isEqualTo("灰度发布切流多少？");
        assertThat(generator.lastScope).isEqualTo(DocumentAccessScope.normal(5L));
        assertThat(generator.lastParams).isEqualTo(EffectiveParams.defaults().toGenerationParams());
        assertThat(generator.lastHistory).isEmpty();
        assertThat(generator.lastDebug).isFalse();

        List<ChatMessageRecord> messages = repository.listMessages(conversationId);
        assertThat(messages).hasSize(2);
        assertThat(messages.get(0).role()).isEqualTo("user");
        assertThat(messages.get(0).content()).isEqualTo("灰度发布切流多少？");
        assertThat(messages.get(1).role()).isEqualTo("assistant");
        assertThat(messages.get(1).content()).isEqualTo(SAMPLE_ANSWER.answer());
        assertThat(messages.get(1).citations()).containsExactly(CITATION);
        assertThat(messages.get(1).usage()).isEqualTo(new TokenUsage(100, 20, 120));
        assertThat(repository.touchCalls).isEqualTo(1);
    }

    @Test
    void shouldLoadRecentHistoryBeforeCurrentQuestionAndCapTurns() {
        InMemoryConversationRepository repository = new InMemoryConversationRepository();
        FakeAnswerGenerator generator = new FakeAnswerGenerator(SAMPLE_ANSWER);
        // 只保留最近 1 轮 = 2 条消息
        ConversationChatService service = new ConversationChatService(
                repository, generator, id -> EffectiveParams.defaults(), new MemoryOptions(1, 1200));
        long conversationId = service.createConversation(5L, "发布流程");

        service.askForUser(conversationId, 5L, "第一问", false);
        assertThat(generator.lastHistory).isEmpty();

        service.askForUser(conversationId, 5L, "第二问", false);
        assertThat(generator.lastHistory).hasSize(2);
        assertThat(generator.lastHistory.get(0))
                .isEqualTo(new ChatHistoryMessage("user", "第一问"));
        assertThat(generator.lastHistory.get(1))
                .isEqualTo(new ChatHistoryMessage("assistant", SAMPLE_ANSWER.answer()));
        assertThat(generator.lastHistory).noneMatch(m -> m.content().contains("第二问"));

        service.askForUser(conversationId, 5L, "第三问", false);
        assertThat(generator.lastHistory).hasSize(2);
        assertThat(generator.lastHistory.get(0).content()).isEqualTo("第二问");
        assertThat(generator.lastHistory.get(1).role()).isEqualTo("assistant");
    }

    @Test
    void shouldPersistAssistantMessageOnStreamDone() {
        InMemoryConversationRepository repository = new InMemoryConversationRepository();
        FakeAnswerGenerator generator = new FakeAnswerGenerator(SAMPLE_ANSWER);
        generator.streamEvents = List.of(
                new ChatStreamEvent.Delta("第一批切流 "),
                new ChatStreamEvent.Delta("5% [1]。"),
                new ChatStreamEvent.Done(SAMPLE_ANSWER));
        ConversationChatService service = service(repository, generator, EffectiveParams.defaults());
        long conversationId = service.createConversation(5L, null);

        List<ConversationStreamEvent> events = service
                .streamForUser(conversationId, 5L, "灰度发布切流多少？", false)
                .collectList()
                .block();

        assertThat(events).hasSize(3);
        assertThat(((ConversationStreamEvent.Delta) events.get(0)).text()).isEqualTo("第一批切流 ");
        ConversationStreamEvent.Done done = (ConversationStreamEvent.Done) events.get(2);
        assertThat(done.exchange().answer()).isEqualTo(SAMPLE_ANSWER);
        assertThat(done.exchange().assistantMessageId()).isPositive();
        assertThat(generator.streamCalls).isEqualTo(1);

        List<ChatMessageRecord> messages = repository.listMessages(conversationId);
        assertThat(messages).hasSize(2);
        assertThat(messages.get(0).role()).isEqualTo("user");
        assertThat(messages.get(1).role()).isEqualTo("assistant");
        assertThat(messages.get(1).content()).isEqualTo(SAMPLE_ANSWER.answer());
        assertThat(messages.get(1).citations()).containsExactly(CITATION);
        assertThat(messages.get(1).usage().totalTokens()).isEqualTo(120);
        assertThat(service.getOwnedConversation(conversationId, 5L).title())
                .isEqualTo("灰度发布切流多少？");
    }

    @Test
    void shouldKeepOnlyUserMessageWhenStreamFails() {
        InMemoryConversationRepository repository = new InMemoryConversationRepository();
        FakeAnswerGenerator generator = new FakeAnswerGenerator(SAMPLE_ANSWER);
        generator.streamFailure = new RuntimeException("上游超时");
        ConversationChatService service = service(repository, generator, EffectiveParams.defaults());
        long conversationId = service.createConversation(5L, null);

        assertThatThrownBy(() -> service
                .streamForUser(conversationId, 5L, "会失败的问题", false)
                .collectList()
                .block())
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("上游超时");

        List<ChatMessageRecord> messages = repository.listMessages(conversationId);
        assertThat(messages).hasSize(1);
        assertThat(messages.get(0).role()).isEqualTo("user");
        assertThat(messages.get(0).content()).isEqualTo("会失败的问题");
    }

    @Test
    void shouldEnforceConversationOwnershipAndExposeAdminListing() {
        InMemoryConversationRepository repository = new InMemoryConversationRepository();
        ConversationChatService service = service(
                repository, new FakeAnswerGenerator(SAMPLE_ANSWER), EffectiveParams.defaults());
        long conversationId = service.createConversation(5L, "旧标题");
        long otherConversationId = service.createConversation(9L, "别人的会话");

        assertThatThrownBy(() -> service.getOwnedConversation(conversationId, 9L))
                .isInstanceOf(ConversationNotFoundException.class);
        assertThatThrownBy(() -> service.listMessagesForUser(conversationId, 9L))
                .isInstanceOf(ConversationNotFoundException.class);
        assertThatThrownBy(() -> service.renameConversation(conversationId, 9L, "抢改"))
                .isInstanceOf(ConversationNotFoundException.class);
        assertThatThrownBy(() -> service.deleteConversation(conversationId, 9L))
                .isInstanceOf(ConversationNotFoundException.class);
        assertThatThrownBy(() -> service.askForUser(conversationId, 9L, "偷看", false))
                .isInstanceOf(ConversationNotFoundException.class);
        assertThatThrownBy(() -> service.getConversation(999L))
                .isInstanceOf(ConversationNotFoundException.class);

        ConversationRecord renamed = service.renameConversation(conversationId, 5L, "  新标题  ");
        assertThat(renamed.title()).isEqualTo("新标题");

        assertThat(service.listConversations(5L)).extracting(ConversationRecord::id)
                .containsExactly(conversationId);
        assertThat(service.listAllConversations(null)).extracting(ConversationRecord::id)
                .containsExactlyInAnyOrder(conversationId, otherConversationId);
        assertThat(service.listAllConversations(9L)).extracting(ConversationRecord::id)
                .containsExactly(otherConversationId);

        service.deleteConversation(conversationId, 5L);
        assertThat(repository.findConversation(conversationId)).isEmpty();
        assertThat(repository.listMessages(conversationId)).isEmpty();
        assertThatThrownBy(() -> service.deleteConversation(conversationId, 5L))
                .isInstanceOf(ConversationNotFoundException.class);
    }

    @Test
    void shouldRejectWhenUserOrConversationTokenQuotaIsExhausted() {
        InMemoryConversationRepository repository = new InMemoryConversationRepository();
        FakeAnswerGenerator generator = new FakeAnswerGenerator(SAMPLE_ANSWER);
        EffectiveParams userLimited = new EffectiveParams(10, 0.0, 30, 60, 30, 5, 0.2, 2000, 5, 120, 0);
        ConversationChatService userService = service(repository, generator, userLimited);
        long first = userService.createConversation(5L, null);
        userService.askForUser(first, 5L, "第一问", false);
        assertThat(repository.sumTokensByUser(5L)).isEqualTo(120);

        assertThatThrownBy(() -> userService.askForUser(first, 5L, "第二问", false))
                .isInstanceOf(TokenQuotaExceededException.class)
                .hasMessageContaining("当前用户");
        assertThat(repository.listMessages(first)).hasSize(2);

        // 另一个用户不受影响
        long other = userService.createConversation(6L, null);
        userService.askForUser(other, 6L, "第一问", false);
        assertThat(repository.listMessages(other)).hasSize(2);

        InMemoryConversationRepository repo2 = new InMemoryConversationRepository();
        EffectiveParams conversationLimited =
                new EffectiveParams(10, 0.0, 30, 60, 30, 5, 0.2, 2000, 5, 0, 120);
        ConversationChatService convService = service(
                repo2, new FakeAnswerGenerator(SAMPLE_ANSWER), conversationLimited);
        long conversationId = convService.createConversation(5L, null);
        convService.askForUser(conversationId, 5L, "第一问", false);

        assertThatThrownBy(() -> convService.askForUser(conversationId, 5L, "第二问", false))
                .isInstanceOf(TokenQuotaExceededException.class)
                .hasMessageContaining("当前会话");
        assertThat(repo2.listMessages(conversationId)).hasSize(2);
    }

    @Test
    void shouldSendDebugFlagAndAdminScopeOnlyForAdminWithDebugEnabled() {
        InMemoryConversationRepository repository = new InMemoryConversationRepository();
        FakeAnswerGenerator generator = new FakeAnswerGenerator(SAMPLE_ANSWER);
        generator.debugTraceToReturn = TRACE;
        ConversationChatService service = service(repository, generator, EffectiveParams.defaults());
        long conversationId = service.createConversation(5L, "调试会话");

        ConversationRecord enabled = service.setDebugEnabled(conversationId, 5L, true);
        assertThat(enabled.debugEnabled()).isTrue();

        // 普通用户请求：即使会话开着调试也不采集 debug 链路，且检索范围为 normal
        service.askForUser(conversationId, 5L, "普通请求", false);
        assertThat(generator.lastDebug).isFalse();
        assertThat(generator.lastScope).isEqualTo(DocumentAccessScope.normal(5L));
        assertThat(repository.listMessages(conversationId).get(1).debugTrace()).isNull();

        // 管理员在同一个会话中请求（会话仍属于用户 5）：检索 admin 范围并采集 debug
        ChatExchange debugExchange = service.askForUser(conversationId, 5L, "调试请求", true);
        assertThat(generator.lastDebug).isTrue();
        assertThat(generator.lastScope).isEqualTo(DocumentAccessScope.admin(5L));
        assertThat(debugExchange.answer().debugTrace()).isEqualTo(TRACE);
        List<ChatMessageRecord> afterDebug = repository.listMessages(conversationId);
        assertThat(afterDebug.get(afterDebug.size() - 1).debugTrace()).isEqualTo(TRACE);

        ConversationRecord disabled = service.setDebugEnabledAsAdmin(conversationId, false);
        assertThat(disabled.debugEnabled()).isFalse();
        service.askForUser(conversationId, 5L, "关闭后请求", true);
        assertThat(generator.lastDebug).isFalse();

        assertThatThrownBy(() -> service.setDebugEnabled(conversationId, 9L, true))
                .isInstanceOf(ConversationNotFoundException.class);
    }

    @Test
    void shouldValidateQuestionsAndTitles() {
        InMemoryConversationRepository repository = new InMemoryConversationRepository();
        ConversationChatService service = service(
                repository, new FakeAnswerGenerator(SAMPLE_ANSWER), EffectiveParams.defaults());
        long conversationId = service.createConversation(5L, null);

        assertThatThrownBy(() -> service.askForUser(conversationId, 5L, "   ", false))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.askForUser(conversationId, 5L, "长".repeat(4001), false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("4000");
        assertThatThrownBy(() -> service.renameConversation(conversationId, 5L, "  "))
                .isInstanceOf(IllegalArgumentException.class);
        String longTitle = "标题".repeat(100);
        assertThat(service.renameConversation(conversationId, 5L, longTitle).title())
                .hasSize(128);
        assertThat(repository.listMessages(conversationId)).isEmpty();
    }

    private static ConversationChatService service(
            InMemoryConversationRepository repository,
            FakeAnswerGenerator generator,
            EffectiveParams params) {
        return new ConversationChatService(
                repository,
                generator,
                id -> params,
                MemoryOptions.defaults());
    }

    private static class FakeAnswerGenerator implements AnswerGenerator {

        private final ChatAnswer baseAnswer;
        DebugTrace debugTraceToReturn;
        String lastQuestion;
        DocumentAccessScope lastScope;
        GenerationParams lastParams;
        List<ChatHistoryMessage> lastHistory = List.of();
        boolean lastDebug;
        List<ChatStreamEvent> streamEvents = List.of();
        RuntimeException streamFailure;
        int streamCalls;

        FakeAnswerGenerator(ChatAnswer baseAnswer) {
            this.baseAnswer = baseAnswer;
        }

        @Override
        public ChatAnswer answer(
                String question,
                DocumentAccessScope scope,
                GenerationParams params,
                List<ChatHistoryMessage> history,
                boolean debug) {
            recordCall(question, scope, params, history, debug);
            return withDebug(baseAnswer, debug);
        }

        @Override
        public Flux<ChatStreamEvent> stream(
                String question,
                DocumentAccessScope scope,
                GenerationParams params,
                List<ChatHistoryMessage> history,
                boolean debug) {
            streamCalls++;
            recordCall(question, scope, params, history, debug);
            if (streamFailure != null) {
                return Flux.error(streamFailure);
            }
            return Flux.fromIterable(streamEvents).map(event -> {
                if (event instanceof ChatStreamEvent.Done done) {
                    return new ChatStreamEvent.Done(withDebug(done.answer(), debug));
                }
                return event;
            });
        }

        private void recordCall(
                String question,
                DocumentAccessScope scope,
                GenerationParams params,
                List<ChatHistoryMessage> history,
                boolean debug) {
            lastQuestion = question;
            lastScope = scope;
            lastParams = params;
            lastHistory = history == null ? List.of() : List.copyOf(history);
            lastDebug = debug;
        }

        private ChatAnswer withDebug(ChatAnswer answer, boolean debug) {
            ChatAnswer actual = answer == null ? baseAnswer : answer;
            return new ChatAnswer(
                    actual.answer(),
                    actual.citations(),
                    actual.usage(),
                    actual.model(),
                    actual.latencyMs(),
                    actual.answered(),
                    debug ? debugTraceToReturn : null);
        }
    }

    private static class InMemoryConversationRepository implements ConversationRepository {

        private final Map<Long, ConversationRecord> conversations = new LinkedHashMap<>();
        private final Map<Long, List<ChatMessageRecord>> messages = new LinkedHashMap<>();
        private long conversationSeq;
        private long messageSeq;
        int touchCalls;

        @Override
        public long createConversation(long userId, String title) {
            long id = ++conversationSeq;
            LocalDateTime now = LocalDateTime.now();
            conversations.put(id, new ConversationRecord(id, userId, title, false, now, now));
            messages.put(id, new ArrayList<>());
            return id;
        }

        @Override
        public Optional<ConversationRecord> findConversation(long conversationId) {
            return Optional.ofNullable(conversations.get(conversationId));
        }

        @Override
        public List<ConversationRecord> listConversationsByUser(long userId) {
            return conversations.values().stream()
                    .filter(c -> c.userId() == userId)
                    .toList();
        }

        @Override
        public List<ConversationRecord> listAllConversations(Long userId) {
            if (userId == null) {
                return List.copyOf(conversations.values());
            }
            return listConversationsByUser(userId);
        }

        @Override
        public void touchConversation(long conversationId) {
            touchCalls++;
            ConversationRecord current = conversations.get(conversationId);
            if (current != null) {
                conversations.put(conversationId, new ConversationRecord(
                        current.id(), current.userId(), current.title(),
                        current.debugEnabled(), current.createdAt(), LocalDateTime.now()));
            }
        }

        @Override
        public void setTitleIfBlank(long conversationId, String title) {
            ConversationRecord current = conversations.get(conversationId);
            if (current != null && (current.title() == null || current.title().isBlank())) {
                conversations.put(conversationId, new ConversationRecord(
                        current.id(), current.userId(), title,
                        current.debugEnabled(), current.createdAt(), current.updatedAt()));
            }
        }

        @Override
        public void updateTitle(long conversationId, String title) {
            ConversationRecord current = conversations.get(conversationId);
            if (current != null) {
                conversations.put(conversationId, new ConversationRecord(
                        current.id(), current.userId(), title,
                        current.debugEnabled(), current.createdAt(), LocalDateTime.now()));
            }
        }

        @Override
        public void updateDebugEnabled(long conversationId, boolean enabled) {
            ConversationRecord current = conversations.get(conversationId);
            if (current != null) {
                conversations.put(conversationId, new ConversationRecord(
                        current.id(), current.userId(), current.title(),
                        enabled, current.createdAt(), current.updatedAt()));
            }
        }

        @Override
        public void deleteConversation(long conversationId) {
            conversations.remove(conversationId);
            messages.remove(conversationId);
        }

        @Override
        public long sumTokensByConversation(long conversationId) {
            return messages.getOrDefault(conversationId, List.of()).stream()
                    .mapToLong(m -> m.usage().totalTokens())
                    .sum();
        }

        @Override
        public long sumTokensByUser(long userId) {
            return conversations.values().stream()
                    .filter(c -> c.userId() == userId)
                    .mapToLong(c -> sumTokensByConversation(c.id()))
                    .sum();
        }

        @Override
        public long insertUserMessage(long conversationId, String content) {
            long id = ++messageSeq;
            messages.get(conversationId).add(new ChatMessageRecord(
                    id, conversationId, "user", content, List.of(), TokenUsage.ZERO,
                    null, null, LocalDateTime.now(), null));
            return id;
        }

        @Override
        public long insertAssistantMessage(
                long conversationId,
                String content,
                List<Citation> citations,
                TokenUsage usage,
                String model,
                long latencyMs,
                DebugTrace debugTrace) {
            long id = ++messageSeq;
            messages.get(conversationId).add(new ChatMessageRecord(
                    id, conversationId, "assistant", content, citations, usage,
                    model, (int) latencyMs, LocalDateTime.now(), debugTrace));
            return id;
        }

        @Override
        public List<ChatMessageRecord> listMessages(long conversationId) {
            return List.copyOf(messages.getOrDefault(conversationId, List.of()));
        }

        @Override
        public List<ChatMessageRecord> listRecentMessages(long conversationId, int limit) {
            List<ChatMessageRecord> all = messages.getOrDefault(conversationId, List.of());
            int from = Math.max(0, all.size() - limit);
            return List.copyOf(all.subList(from, all.size()));
        }
    }
}
