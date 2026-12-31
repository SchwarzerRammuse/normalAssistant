package com.normalassistant.generation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.stereotype.Service;

import com.normalassistant.debug.DebugTrace;
import com.normalassistant.document.chunk.TokenCounter;
import com.normalassistant.memory.MemoryOptions;
import com.normalassistant.retrieval.ChunkSearchService;
import com.normalassistant.retrieval.DocumentAccessScope;
import com.normalassistant.retrieval.RetrievalRequest;
import com.normalassistant.retrieval.SearchOutcome;
import com.normalassistant.retrieval.SearchTrace;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * 核心 RAG 回答服务：混合召回（dense + 关键词 + RRF）-> rerank + 最低分过滤 -> 组装上下文 -> 调 LLM 生成带引用的回答。
 *
 * <p>没有命中可用上下文时直接返回兜底文案，不调用大模型，避免无依据生成。
 * 短期记忆只把最近若干轮对话放进生成提示词，用于理解上下文与指代；事实依据仍只能来自本轮检索上下文。
 * 会话级 debug 开启时记录完整链路：参数、候选、融合、rerank 过滤原因、上下文、prompt 与用量。</p>
 */
@Service
public class ChatGenerationService implements AnswerGenerator {

    private static final Logger log = LoggerFactory.getLogger(ChatGenerationService.class);

    public static final String NO_ANSWER_TEXT = "没有在当前知识库中找到与该问题相关的资料，暂时无法回答。";

    private static final Pattern CITATION_MARKER = Pattern.compile("[ \\t]*\\[\\d+]");

    private static final String BASE_SYSTEM_PROMPT = """
            你是 normalAssistant 私有知识问答助手。请只依据用户提供的【参考资料】回答：
            1. 尽量使用资料中的原话和细节，不要编造资料里没有的信息；
            2. 在相关句子后标注引用编号，例如 [1]、[2]，编号必须与资料中的编号一致；
            3. 如果资料不足以回答，直接说明“根据当前知识库资料无法确定”；
            4. 使用自然、简洁的中文回答；
            5. 可以使用【最近对话】理解指代和上下文，但事实依据仍只能来自【参考资料】，不要复述与本轮无关的历史内容。
            """;

    private final ChunkSearchService searchService;
    private final PromptContextBuilder contextBuilder;
    private final ChatClient chatClient;
    private final TokenCounter tokenCounter;
    private final MemoryOptions memoryOptions;

    public ChatGenerationService(
            ChunkSearchService searchService,
            PromptContextBuilder contextBuilder,
            ChatClient chatClient,
            TokenCounter tokenCounter,
            MemoryOptions memoryOptions) {
        this.searchService = Objects.requireNonNull(searchService, "searchService 不能为空");
        this.contextBuilder = Objects.requireNonNull(contextBuilder, "contextBuilder 不能为空");
        this.chatClient = Objects.requireNonNull(chatClient, "chatClient 不能为空");
        this.tokenCounter = Objects.requireNonNull(tokenCounter, "tokenCounter 不能为空");
        this.memoryOptions = Objects.requireNonNull(memoryOptions, "memoryOptions 不能为空");
    }

    public static GenerationParams defaultParams() {
        return new GenerationParams(10, 0.0, 30, 60, 30, 5, 0.2, 2000, 5);
    }

    /** 兼容便捷调用：使用默认检索/上下文参数和空历史、关闭 debug。 */
    public ChatAnswer answer(String question, DocumentAccessScope scope) {
        return answer(question, scope, defaultParams(), List.of(), false);
    }

    public ChatAnswer answer(
            String question,
            DocumentAccessScope scope,
            GenerationParams params,
            List<ChatHistoryMessage> history,
            boolean debug) {
        validateQuestion(question);
        Objects.requireNonNull(scope, "scope 不能为空");
        Objects.requireNonNull(params, "params 不能为空");
        String trimmedQuestion = question.trim();
        PreparedPrompt prepared = prepare(trimmedQuestion, scope, params, history, debug);

        BuiltContext context = prepared.context();
        if (context.citations().isEmpty()) {
            long elapsedMs = elapsedMillis(prepared.startNanos());
            log.info("没有可用上下文，返回兜底回答：耗时 {} ms", elapsedMs);
            DebugTrace trace = prepared.debug()
                    ? buildDebugTrace(prepared, TokenUsage.ZERO, "none", elapsedMs, false)
                    : null;
            return new ChatAnswer(
                    NO_ANSWER_TEXT, List.of(), TokenUsage.ZERO, "none", elapsedMs, false, trace);
        }

        ChatResponse response;
        try {
            response = chatClient.prompt()
                    .system(prepared.systemPrompt())
                    .user(prepared.userPrompt())
                    .call()
                    .chatResponse();
        } catch (RuntimeException ex) {
            throw new ChatGenerationException(
                    "大模型调用失败，问题长度=" + trimmedQuestion.length(), ex);
        }

        String answerText = extractAnswer(response);
        TokenUsage usage = resolveUsage(
                extractUsage(response), prepared.systemPrompt(), prepared.userPrompt(), answerText);
        String model = extractModel(response, "unknown");
        long elapsedMs = elapsedMillis(prepared.startNanos());
        log.info("RAG 回答完成：历史消息 {} 条，引用 {} 条，promptTokens={}，completionTokens={}，耗时 {} ms",
                prepared.historyBlock().messageCount(), context.citations().size(),
                usage.promptTokens(), usage.completionTokens(), elapsedMs);
        DebugTrace trace = prepared.debug()
                ? buildDebugTrace(prepared, usage, model, elapsedMs, true)
                : null;
        return new ChatAnswer(answerText, context.citations(), usage, model, elapsedMs, true, trace);
    }

    public Flux<ChatStreamEvent> stream(
            String question,
            DocumentAccessScope scope,
            GenerationParams params,
            List<ChatHistoryMessage> history,
            boolean debug) {
        validateQuestion(question);
        Objects.requireNonNull(scope, "scope 不能为空");
        Objects.requireNonNull(params, "params 不能为空");
        String trimmedQuestion = question.trim();
        PreparedPrompt prepared = prepare(trimmedQuestion, scope, params, history, debug);
        BuiltContext context = prepared.context();

        if (context.citations().isEmpty()) {
            long elapsedMs = elapsedMillis(prepared.startNanos());
            log.info("没有可用上下文，返回流式兜底回答：耗时 {} ms", elapsedMs);
            DebugTrace trace = prepared.debug()
                    ? buildDebugTrace(prepared, TokenUsage.ZERO, "none", elapsedMs, false)
                    : null;
            ChatAnswer fallback = new ChatAnswer(
                    NO_ANSWER_TEXT, List.of(), TokenUsage.ZERO, "none", elapsedMs, false, trace);
            return Flux.just(
                    new ChatStreamEvent.Delta(NO_ANSWER_TEXT),
                    new ChatStreamEvent.Done(fallback));
        }

        return Flux.defer(() -> {
            StringBuilder answerBuffer = new StringBuilder();
            AtomicReference<TokenUsage> usageRef = new AtomicReference<>(TokenUsage.ZERO);
            AtomicReference<String> modelRef = new AtomicReference<>("unknown");

            Flux<ChatStreamEvent> deltas = chatClient.prompt()
                    .system(prepared.systemPrompt())
                    .user(prepared.userPrompt())
                    .stream()
                    .chatResponse()
                    .<ChatStreamEvent>handle((response, sink) -> {
                        if (response == null) {
                            return;
                        }
                        String delta = extractDelta(response);
                        if (delta != null && !delta.isEmpty()) {
                            answerBuffer.append(delta);
                            sink.next(new ChatStreamEvent.Delta(delta));
                        }
                        TokenUsage chunkUsage = extractUsage(response);
                        if (hasUsage(chunkUsage)) {
                            usageRef.set(chunkUsage);
                        }
                        String model = extractModel(response, null);
                        if (model != null) {
                            modelRef.set(model);
                        }
                    })
                    .onErrorMap(
                            ex -> !(ex instanceof ChatGenerationException),
                            ex -> new ChatGenerationException(
                                    "流式大模型调用失败，问题长度=" + trimmedQuestion.length(),
                                    ex));

            Mono<ChatStreamEvent> done = Mono.defer(() -> {
                String answerText = answerBuffer.toString().strip();
                if (answerText.isEmpty()) {
                    return Mono.error(new ChatGenerationException("大模型返回了空回答"));
                }
                long elapsedMs = elapsedMillis(prepared.startNanos());
                TokenUsage usage = resolveUsage(
                        usageRef.get(), prepared.systemPrompt(), prepared.userPrompt(), answerText);
                String model = modelRef.get();
                DebugTrace trace = prepared.debug()
                        ? buildDebugTrace(prepared, usage, model, elapsedMs, true)
                        : null;
                ChatAnswer answer = new ChatAnswer(
                        answerText, context.citations(), usage, model, elapsedMs, true, trace);
                log.info("RAG 流式回答完成：历史消息 {} 条，引用 {} 条，promptTokens={}，completionTokens={}，耗时 {} ms",
                        prepared.historyBlock().messageCount(), context.citations().size(),
                        usage.promptTokens(), usage.completionTokens(), elapsedMs);
                return Mono.just(new ChatStreamEvent.Done(answer));
            });

            return Flux.concat(deltas, done);
        });
    }

    private PreparedPrompt prepare(
            String question,
            DocumentAccessScope scope,
            GenerationParams params,
            List<ChatHistoryMessage> history,
            boolean debug) {
        long startNanos = System.nanoTime();
        RetrievalRequest denseRequest = new RetrievalRequest(
                question, params.denseTopK(), params.similarityThreshold(), scope);
        SearchOutcome searchOutcome = searchService.searchWithTrace(
                denseRequest,
                params.keywordTopK(),
                params.rrfK(),
                params.candidateTopK(),
                params.rerankTopN(),
                params.rerankMinScore());
        BuiltContext context = contextBuilder.build(
                searchOutcome.chunks(),
                new ContextOptions(params.contextMaxTokens(), params.contextMaxChunks()));
        SearchTrace searchTrace = debug ? searchOutcome.trace() : null;
        String systemPrompt = BASE_SYSTEM_PROMPT;
        HistoryBlock historyBlock = formatHistory(history);
        String userPrompt = context.citations().isEmpty()
                ? ""
                : buildUserPrompt(question, context.text(), historyBlock.text());
        return new PreparedPrompt(
                context, systemPrompt, userPrompt, startNanos, historyBlock,
                debug, searchTrace, params, question, scope);
    }

    private DebugTrace buildDebugTrace(
            PreparedPrompt prepared,
            TokenUsage usage,
            String model,
            long latencyMs,
            boolean answered) {
        SearchTrace searchTrace = prepared.searchTrace();
        GenerationParams params = prepared.params();
        List<DebugTrace.ChunkInfo> dense = searchTrace.denseCandidates().stream()
                .map(chunk -> new DebugTrace.ChunkInfo(
                        chunk.chunkId(), chunk.documentId(), chunk.versionId(), chunk.chunkIndex(),
                        chunk.text(), chunk.headingPath(), chunk.score()))
                .toList();
        List<DebugTrace.ChunkInfo> keyword = searchTrace.keywordCandidates().stream()
                .map(chunk -> new DebugTrace.ChunkInfo(
                        chunk.chunkId(), chunk.documentId(), chunk.versionId(), chunk.chunkIndex(),
                        chunk.text(), chunk.headingPath(), chunk.score()))
                .toList();
        List<DebugTrace.FusedInfo> fused = searchTrace.fusedCandidates().stream()
                .map(item -> new DebugTrace.FusedInfo(
                        item.chunkId(), item.documentId(), item.versionId(), item.chunkIndex(),
                        item.text(), item.headingPath(),
                        item.fusionScore(), item.denseRank(), item.keywordRank(), item.coarseRank()))
                .toList();
        List<DebugTrace.RerankInfo> rerank = searchTrace.rerankCandidates().stream()
                .map(item -> new DebugTrace.RerankInfo(
                        item.chunkId(), item.documentId(), item.versionId(), item.chunkIndex(),
                        item.text(), item.headingPath(),
                        item.rerankScore(), item.coarseRank(), item.rerankOrder(),
                        item.kept(), item.dropReason()))
                .toList();
        List<DebugTrace.RerankInfo> finalCandidates = searchTrace.finalCandidates().stream()
                .map(chunk -> new DebugTrace.RerankInfo(
                        chunk.chunk().chunkId(), chunk.chunk().documentId(), chunk.chunk().versionId(),
                        chunk.chunk().chunkIndex(), chunk.chunk().text(), chunk.chunk().headingPath(),
                        chunk.rerankScore(), chunk.vectorRank(), chunk.rerankRank(), true, null))
                .toList();
        List<DebugTrace.ContextInfo> contextCandidates = prepared.context().citations().stream()
                .map(citation -> new DebugTrace.ContextInfo(
                        citation.index(), citation.chunkId(), citation.documentId(), citation.versionId(),
                        citation.documentTitle(), citation.versionNo(), citation.chunkIndex(),
                        citation.text(), citation.headingPath(),
                        citation.retrievalScore(), citation.rerankScore()))
                .toList();

        DebugTrace.RequestInfo request = new DebugTrace.RequestInfo(
                prepared.question(),
                accessScopeDescription(prepared.scope()),
                prepared.historyBlock().messageCount(),
                params.denseTopK(),
                params.similarityThreshold(),
                searchTrace.keywordTopK(),
                searchTrace.rrfK(),
                searchTrace.candidateTopK(),
                params.rerankTopN(),
                params.rerankMinScore(),
                params.contextMaxTokens(),
                params.contextMaxChunks());
        DebugTrace.RetrievalInfo retrieval = new DebugTrace.RetrievalInfo(
                dense, keyword, searchTrace.keywordDegraded(), searchTrace.keywordError(),
                fused, rerank, finalCandidates, contextCandidates,
                searchTrace.skipReason(), searchTrace.elapsedMs());
        DebugTrace.PromptInfo prompt = new DebugTrace.PromptInfo(
                prepared.systemPrompt(), prepared.userPrompt(), prepared.context().text(),
                prepared.context().tokenCount(), prepared.context().citations().size(),
                prepared.historyBlock().text(), prepared.historyBlock().messageCount());
        DebugTrace.GenerationInfo generation = new DebugTrace.GenerationInfo(
                model, usage.promptTokens(), usage.completionTokens(), usage.totalTokens(),
                latencyMs, answered);
        return new DebugTrace(request, retrieval, prompt, generation);
    }

    private static String accessScopeDescription(DocumentAccessScope scope) {
        if (scope.admin()) {
            return "admin：全部未删除文档的 active 版本";
        }
        return "normal：visibility=PUBLIC OR owner_user_id=" + scope.userId() + "，且仅 active 版本";
    }

    /**
     * 取最近 maxTurns 轮、并按 maxTokens 预算裁剪（从最新消息往前保留）。
     * 历史回答里的 [1]/[2] 引用标记会被去掉，避免模型把它们当成本轮参考资料编号。
     */
    private HistoryBlock formatHistory(List<ChatHistoryMessage> history) {
        if (history == null || history.isEmpty()) {
            return new HistoryBlock("", 0);
        }
        int maxMessages = memoryOptions.maxTurns() * 2;
        List<ChatHistoryMessage> recent = history.size() > maxMessages
                ? history.subList(history.size() - maxMessages, history.size())
                : history;
        List<String> keptReversed = new ArrayList<>();
        int usedTokens = 0;
        for (int i = recent.size() - 1; i >= 0; i--) {
            ChatHistoryMessage message = recent.get(i);
            if (message == null) {
                continue;
            }
            String content = CITATION_MARKER.matcher(message.content()).replaceAll("").strip();
            if (content.isEmpty()) {
                continue;
            }
            String prefix = "user".equals(message.role()) ? "用户：" : "助手：";
            String line = prefix + content;
            int lineTokens = tokenCounter.count(line);
            if (usedTokens + lineTokens <= memoryOptions.maxTokens()) {
                keptReversed.add(line);
                usedTokens += lineTokens;
                continue;
            }
            if (keptReversed.isEmpty()) {
                int remaining = memoryOptions.maxTokens() - tokenCounter.count(prefix);
                if (remaining > 0) {
                    String truncated = tokenCounter.truncate(content, remaining);
                    if (!truncated.isBlank()) {
                        keptReversed.add(prefix + truncated.strip());
                    }
                }
            }
            break;
        }
        if (keptReversed.isEmpty()) {
            return new HistoryBlock("", 0);
        }
        Collections.reverse(keptReversed);
        return new HistoryBlock(String.join("\n", keptReversed), keptReversed.size());
    }

    private static void validateQuestion(String question) {
        if (question == null || question.isBlank()) {
            throw new IllegalArgumentException("question 不能为空");
        }
    }

    private static String buildUserPrompt(String question, String contextText, String historyText) {
        StringBuilder prompt = new StringBuilder();
        if (historyText != null && !historyText.isBlank()) {
            prompt.append("【最近对话】\n")
                    .append(historyText)
                    .append("\n\n");
        }
        prompt.append("""
                【参考资料】
                %s

                【问题】
                %s

                请根据参考资料回答，并使用 [编号] 标注引用来源。
                """.formatted(contextText, question));
        return prompt.toString();
    }

    private static String extractAnswer(ChatResponse response) {
        if (response == null || response.getResult() == null
                || response.getResult().getOutput() == null
                || response.getResult().getOutput().getText() == null
                || response.getResult().getOutput().getText().isBlank()) {
            throw new ChatGenerationException("大模型返回了空回答");
        }
        return response.getResult().getOutput().getText().strip();
    }

    private static String extractDelta(ChatResponse response) {
        if (response.getResults() == null || response.getResults().isEmpty()) {
            return null;
        }
        Generation generation = response.getResult();
        if (generation == null || generation.getOutput() == null) {
            return null;
        }
        return generation.getOutput().getText();
    }

    private static String extractModel(ChatResponse response, String fallback) {
        if (response == null || response.getMetadata() == null) {
            return fallback;
        }
        String model = response.getMetadata().getModel();
        return model == null || model.isBlank() ? fallback : model;
    }

    private static TokenUsage extractUsage(ChatResponse response) {
        if (response == null || response.getMetadata() == null) {
            return TokenUsage.ZERO;
        }
        Usage usage = response.getMetadata().getUsage();
        if (usage == null) {
            return TokenUsage.ZERO;
        }
        return TokenUsage.from(
                usage.getPromptTokens(),
                usage.getCompletionTokens(),
                usage.getTotalTokens());
    }

    private TokenUsage resolveUsage(
            TokenUsage usage, String systemPrompt, String userPrompt, String answerText) {
        if (hasUsage(usage)) {
            return usage;
        }
        int promptTokens = tokenCounter.count(systemPrompt) + tokenCounter.count(userPrompt);
        int completionTokens = tokenCounter.count(answerText);
        log.warn("大模型响应未返回 token usage，使用本地 tokenizer 估算：prompt={}，completion={}",
                promptTokens, completionTokens);
        return new TokenUsage(promptTokens, completionTokens, promptTokens + completionTokens);
    }

    private static boolean hasUsage(TokenUsage usage) {
        return usage != null
                && (usage.promptTokens() > 0 || usage.completionTokens() > 0 || usage.totalTokens() > 0);
    }

    private static long elapsedMillis(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000;
    }

    private record HistoryBlock(String text, int messageCount) {
    }

    private record PreparedPrompt(
            BuiltContext context,
            String systemPrompt,
            String userPrompt,
            long startNanos,
            HistoryBlock historyBlock,
            boolean debug,
            SearchTrace searchTrace,
            GenerationParams params,
            String question,
            DocumentAccessScope scope) {
    }
}
