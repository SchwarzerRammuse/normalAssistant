package com.normalassistant.generation;

import java.util.List;

import com.normalassistant.retrieval.DocumentAccessScope;

import reactor.core.publisher.Flux;

/** 生成阶段统一接口，便于会话服务与单元测试替换。 */
public interface AnswerGenerator {

    ChatAnswer answer(
            String question,
            DocumentAccessScope scope,
            GenerationParams params,
            List<ChatHistoryMessage> history,
            boolean debug);

    Flux<ChatStreamEvent> stream(
            String question,
            DocumentAccessScope scope,
            GenerationParams params,
            List<ChatHistoryMessage> history,
            boolean debug);
}
