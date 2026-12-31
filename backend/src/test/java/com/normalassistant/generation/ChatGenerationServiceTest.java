package com.normalassistant.generation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;

import com.normalassistant.debug.DebugTrace;
import com.normalassistant.document.chunk.TokenCounter;
import com.normalassistant.memory.MemoryOptions;
import com.normalassistant.retrieval.ChunkSearchService;
import com.normalassistant.retrieval.DenseChunkRetriever;
import com.normalassistant.retrieval.DocumentAccessScope;
import com.normalassistant.retrieval.KeywordChunkRetriever;
import com.normalassistant.retrieval.RerankedChunk;
import com.normalassistant.retrieval.RetrievedChunk;
import com.normalassistant.retrieval.RetrievalOptions;
import com.normalassistant.retrieval.RetrievalRequest;
import com.normalassistant.rerank.RerankClient;
import com.normalassistant.rerank.RerankItem;
import com.normalassistant.rerank.RerankOptions;

import reactor.core.publisher.Flux;

class ChatGenerationServiceTest {

    private static final DocumentAccessScope SCOPE = DocumentAccessScope.normal(42L);

    private DenseChunkRetriever denseRetriever;
    private KeywordChunkRetriever keywordRetriever;
    private RerankClient rerankClient;
    private FakeChatModel chatModel;
    private TokenCounter tokenCounter;

    @BeforeEach
    void setUp() {
        denseRetriever = mock(DenseChunkRetriever.class);
        keywordRetriever = mock(KeywordChunkRetriever.class);
        rerankClient = mock(RerankClient.class);
        chatModel = new FakeChatModel();
        tokenCounter = new CharTokenCounter();
    }

    @Test
    void shouldGenerateAnswerWithCitationsPromptAndTokenUsage() {
        RetrievedChunk chunk = chunk(101L, "灰度发布第一批切流 5%，错误率超过 1% 时回滚。");
        when(denseRetriever.search(any())).thenReturn(List.of(chunk));
        when(keywordRetriever.search(anyString(), anyInt(), any())).thenReturn(List.of());
        when(rerankClient.rerank(anyString(), any(), anyInt()))
                .thenReturn(List.of(new RerankItem(0, 0.95)));
        chatModel.response = response("灰度发布第一批切流 5%，错误率超过 1% 时回滚 [1]。", 120, 25, 145);
        ChatGenerationService service = generationService(new MemoryOptions(6, 1200));

        GenerationParams params = new GenerationParams(10, 0.0, 30, 60, 30, 5, 0.2, 2000, 5);
        ChatAnswer answer = service.answer(
                "  灰度发布第一批切流多少？ ", SCOPE, params, List.of(), false);

        assertThat(answer.answered()).isTrue();
        assertThat(answer.answer()).isEqualTo("灰度发布第一批切流 5%，错误率超过 1% 时回滚 [1]。");
        assertThat(answer.model()).isEqualTo("deepseek-chat");
        assertThat(answer.usage()).isEqualTo(new TokenUsage(120, 25, 145));
        assertThat(answer.debugTrace()).isNull();
        assertThat(answer.citations()).hasSize(1);
        Citation citation = answer.citations().get(0);
        assertThat(citation.index()).isEqualTo(1);
        assertThat(citation.documentTitle()).isEqualTo("星云项目运维手册");
        assertThat(citation.versionNo()).isEqualTo(3);
        assertThat(citation.headingPath()).isEqualTo("二、灰度发布流程");
        assertThat(citation.blockStart()).isEqualTo(4);
        assertThat(citation.blockEnd()).isEqualTo(6);
        assertThat(citation.rerankScore()).isEqualTo(0.95);

        ArgumentCaptor<RetrievalRequest> denseCaptor = ArgumentCaptor.forClass(RetrievalRequest.class);
        verify(denseRetriever).search(denseCaptor.capture());
        assertThat(denseCaptor.getValue().query()).isEqualTo("灰度发布第一批切流多少？");
        assertThat(denseCaptor.getValue().topK()).isEqualTo(10);
        assertThat(denseCaptor.getValue().scope()).isEqualTo(SCOPE);
        verify(keywordRetriever).search("灰度发布第一批切流多少？", 30, SCOPE);

        Prompt prompt = chatModel.lastPrompt;
        assertThat(prompt).isNotNull();
        assertThat(prompt.getSystemMessage().getText())
                .contains("normalAssistant")
                .contains("【参考资料】")
                .contains("引用编号");
        String userText = prompt.getUserMessage().getText();
        assertThat(userText)
                .contains("【参考资料】")
                .contains("[1] 文档：《星云项目运维手册》 v3 | 章节：二、灰度发布流程 | 切片 #1 | 块 4-6")
                .contains("灰度发布第一批切流 5%")
                .contains("【问题】")
                .contains("灰度发布第一批切流多少？")
                .doesNotContain("【最近对话】");
    }

    @Test
    void shouldTrimHistoryByTurnsAndStripOldCitationMarkers() {
        when(denseRetriever.search(any()))
                .thenReturn(List.of(chunk(101L, "灰度发布第一批切流 5%，错误率超过 1% 时回滚。")));
        when(keywordRetriever.search(anyString(), anyInt(), any())).thenReturn(List.of());
        when(rerankClient.rerank(anyString(), any(), anyInt()))
                .thenReturn(List.of(new RerankItem(0, 0.95)));
        chatModel.response = response("第一批切流 5% [1]。", 100, 20, 120);
        // 只保留最近 1 轮 = 2 条消息
        ChatGenerationService service = generationService(new MemoryOptions(1, 1200));
        List<ChatHistoryMessage> history = List.of(
                new ChatHistoryMessage("user", "第一问"),
                new ChatHistoryMessage("assistant", "第一答 [1]。"),
                new ChatHistoryMessage("user", "第二问：灰度发布呢？"),
                new ChatHistoryMessage("assistant", "第二答：切流 5% [1]。"));

        service.answer("那错误率超过多少回滚？", SCOPE, ChatGenerationService.defaultParams(),
                history, false);

        String userText = chatModel.lastPrompt.getUserMessage().getText();
        assertThat(userText)
                .contains("【最近对话】")
                .contains("用户：第二问：灰度发布呢？")
                .contains("助手：第二答：切流 5%。")
                .doesNotContain("第一问")
                .doesNotContain("第一答")
                .doesNotContain("第二答：切流 5% [1]");
    }

    @Test
    void shouldReturnFallbackWithoutCallingLlmWhenNoContext() {
        when(denseRetriever.search(any())).thenReturn(List.of());
        when(keywordRetriever.search(anyString(), anyInt(), any())).thenReturn(List.of());
        ChatGenerationService service = generationService(new MemoryOptions(6, 1200));

        ChatAnswer answer = service.answer(
                "完全无关的问题", SCOPE, ChatGenerationService.defaultParams(), List.of(), false);

        assertThat(answer.answered()).isFalse();
        assertThat(answer.answer()).isEqualTo(ChatGenerationService.NO_ANSWER_TEXT);
        assertThat(answer.citations()).isEmpty();
        assertThat(answer.usage()).isEqualTo(TokenUsage.ZERO);
        assertThat(answer.model()).isEqualTo("none");
        assertThat(chatModel.calls).isZero();
        verify(rerankClient, never()).rerank(anyString(), any(), anyInt());
    }

    @Test
    void shouldStreamDeltasAndFinalAnswerWithUsage() {
        when(denseRetriever.search(any())).thenReturn(List.of(chunk(101L, "灰度发布第一批切流 5%。")));
        when(keywordRetriever.search(anyString(), anyInt(), any())).thenReturn(List.of());
        when(rerankClient.rerank(anyString(), any(), anyInt()))
                .thenReturn(List.of(new RerankItem(0, 0.95)));
        chatModel.streamChunks = List.of(
                streamResponse("第一批切流 ", 0, 0, 0),
                streamResponse("5% [1]。", 40, 7, 47));
        ChatGenerationService service = generationService(new MemoryOptions(6, 1200));

        List<ChatStreamEvent> events = service.stream(
                        "灰度发布切流多少？", SCOPE, ChatGenerationService.defaultParams(),
                        List.of(), false)
                .collectList()
                .block();

        assertThat(events).hasSize(3);
        assertThat(((ChatStreamEvent.Delta) events.get(0)).text()).isEqualTo("第一批切流 ");
        assertThat(((ChatStreamEvent.Delta) events.get(1)).text()).isEqualTo("5% [1]。");
        ChatStreamEvent.Done done = (ChatStreamEvent.Done) events.get(2);
        assertThat(done.answer().answer()).isEqualTo("第一批切流 5% [1]。");
        assertThat(done.answer().usage()).isEqualTo(new TokenUsage(40, 7, 47));
        assertThat(done.answer().citations()).hasSize(1);
        assertThat(done.answer().answered()).isTrue();
        assertThat(chatModel.streamCalls).isEqualTo(1);
    }

    @Test
    void shouldEmitStreamFallbackWhenNoContext() {
        when(denseRetriever.search(any())).thenReturn(List.of());
        when(keywordRetriever.search(anyString(), anyInt(), any())).thenReturn(List.of());
        ChatGenerationService service = generationService(new MemoryOptions(6, 1200));

        List<ChatStreamEvent> events = service.stream(
                        "完全无关的问题", SCOPE, ChatGenerationService.defaultParams(),
                        List.of(), false)
                .collectList()
                .block();

        assertThat(events).hasSize(2);
        assertThat(((ChatStreamEvent.Delta) events.get(0)).text())
                .isEqualTo(ChatGenerationService.NO_ANSWER_TEXT);
        ChatStreamEvent.Done done = (ChatStreamEvent.Done) events.get(1);
        assertThat(done.answer().answered()).isFalse();
        assertThat(done.answer().model()).isEqualTo("none");
        assertThat(chatModel.streamCalls).isZero();
    }

    @Test
    void shouldCaptureFullDebugTraceOnlyWhenDebugEnabled() {
        when(denseRetriever.search(any())).thenReturn(List.of(chunk(101L, "灰度发布第一批切流 5%。")));
        when(keywordRetriever.search(anyString(), anyInt(), any()))
                .thenReturn(List.of(chunk(101L, "灰度发布第一批切流 5%。")));
        when(rerankClient.rerank(anyString(), any(), anyInt()))
                .thenReturn(List.of(new RerankItem(0, 0.95)));
        chatModel.response = response("切流 5% [1]。", 50, 10, 60);
        ChatGenerationService service = generationService(new MemoryOptions(6, 1200));

        ChatAnswer debugAnswer = service.answer(
                "灰度发布切流多少？", SCOPE, ChatGenerationService.defaultParams(),
                List.of(new ChatHistoryMessage("user", "之前问了发布流程")), true);

        DebugTrace trace = debugAnswer.debugTrace();
        assertThat(trace).isNotNull();
        assertThat(trace.request().question()).isEqualTo("灰度发布切流多少？");
        assertThat(trace.request().accessScope()).contains("normal").contains("owner_user_id=42");
        assertThat(trace.request().historyCount()).isEqualTo(1);
        assertThat(trace.request().denseTopK()).isEqualTo(10);
        assertThat(trace.request().keywordTopK()).isEqualTo(30);
        assertThat(trace.request().rrfK()).isEqualTo(60);
        assertThat(trace.request().candidateTopK()).isEqualTo(30);
        assertThat(trace.retrieval().denseCandidates()).hasSize(1);
        assertThat(trace.retrieval().keywordCandidates()).hasSize(1);
        assertThat(trace.retrieval().fusedCandidates()).hasSize(1);
        assertThat(trace.retrieval().rerankCandidates()).hasSize(1);
        assertThat(trace.retrieval().finalCandidates()).hasSize(1);
        assertThat(trace.retrieval().contextCandidates()).hasSize(1);
        assertThat(trace.retrieval().rerankCandidates().get(0).kept()).isTrue();
        assertThat(trace.prompt().systemPrompt()).contains("normalAssistant");
        assertThat(trace.prompt().userPrompt()).contains("灰度发布第一批切流 5%");
        assertThat(trace.prompt().contextTokens()).isEqualTo(tokenCounter.count(trace.prompt().contextText()));
        assertThat(trace.prompt().citationCount()).isEqualTo(1);
        assertThat(trace.prompt().historyText()).contains("用户：之前问了发布流程");
        assertThat(trace.generation().model()).isEqualTo("deepseek-chat");
        assertThat(trace.generation().totalTokens()).isEqualTo(60);
        assertThat(trace.generation().answered()).isTrue();

        ChatAnswer nonDebug = service.answer(
                "灰度发布切流多少？", SCOPE, ChatGenerationService.defaultParams(), List.of(), false);
        assertThat(nonDebug.debugTrace()).isNull();
    }

    @Test
    void shouldRecordFilteredRerankCandidatesInDebugTrace() {
        RetrievedChunk low = chunk(102L, "不相关切片");
        when(denseRetriever.search(any()))
                .thenReturn(List.of(chunk(101L, "灰度发布第一批切流 5%。"), low));
        when(keywordRetriever.search(anyString(), anyInt(), any())).thenReturn(List.of());
        when(rerankClient.rerank(anyString(), any(), anyInt()))
                .thenReturn(List.of(new RerankItem(0, 0.95), new RerankItem(1, 0.05)));
        chatModel.response = response("切流 5% [1]。", 50, 10, 60);
        ChatGenerationService service = generationService(new MemoryOptions(6, 1200));

        ChatAnswer answer = service.answer(
                "灰度发布切流多少？", SCOPE, ChatGenerationService.defaultParams(),
                List.of(), true);

        assertThat(answer.citations()).hasSize(1);
        assertThat(answer.debugTrace().retrieval().rerankCandidates()).hasSize(2);
        DebugTrace.RerankInfo dropped = answer.debugTrace().retrieval().rerankCandidates().get(1);
        assertThat(dropped.kept()).isFalse();
        assertThat(dropped.dropReason()).contains("minScore");
        assertThat(answer.debugTrace().retrieval().contextCandidates()).hasSize(1);
    }

    private ChatGenerationService generationService(MemoryOptions memoryOptions) {
        ChunkSearchService searchService = new ChunkSearchService(
                denseRetriever,
                keywordRetriever,
                rerankClient,
                new RerankOptions(30, 5, 0.2),
                new RetrievalOptions(10, 0.0, 30, 60));
        PromptContextBuilder contextBuilder = new PromptContextBuilder(
                tokenCounter,
                new ContextOptions(1000, 5),
                (documentId, versionId, chunkId) ->
                        new CitationMetadata("星云项目运维手册", 3, 4, 6));
        return new ChatGenerationService(
                searchService,
                contextBuilder,
                ChatClient.create(chatModel),
                tokenCounter,
                memoryOptions);
    }

    private static RetrievedChunk chunk(long chunkId, String text) {
        return new RetrievedChunk(
                "point-" + chunkId, chunkId, 3L, 7L, 1, text, 20,
                "二、灰度发布流程", "PUBLIC", 0L, 0.7);
    }

    private static ChatResponse response(String text, int prompt, int completion, int total) {
        ChatResponseMetadata metadata = ChatResponseMetadata.builder()
                .model("deepseek-chat")
                .usage(new DefaultUsage(prompt, completion, total))
                .build();
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text))), metadata);
    }

    private static ChatResponse streamResponse(String text, int prompt, int completion, int total) {
        return response(text, prompt, completion, total);
    }

    private static class FakeChatModel implements ChatModel {

        int calls;
        int streamCalls;
        Prompt lastPrompt;
        Prompt streamPrompt;
        ChatResponse response;
        List<ChatResponse> streamChunks = List.of();
        RuntimeException failure;

        @Override
        public ChatResponse call(Prompt prompt) {
            calls++;
            lastPrompt = prompt;
            if (failure != null) {
                throw failure;
            }
            return response;
        }

        @Override
        public Flux<ChatResponse> stream(Prompt prompt) {
            streamCalls++;
            streamPrompt = prompt;
            return Flux.fromIterable(streamChunks);
        }
    }

    private static class CharTokenCounter implements TokenCounter {

        @Override
        public int count(String text) {
            return text == null ? 0 : text.length();
        }

        @Override
        public String truncate(String text, int maxTokens) {
            if (text == null || maxTokens <= 0) {
                return "";
            }
            return text.length() <= maxTokens ? text : text.substring(0, maxTokens);
        }

        @Override
        public List<String> split(String text, int maxTokens, int overlapTokens) {
            if (text == null || text.isEmpty()) {
                return List.of();
            }
            return List.of(text);
        }
    }
}
