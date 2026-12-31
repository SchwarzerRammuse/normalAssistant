package com.normalassistant.runtime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.normalassistant.generation.ContextOptions;
import com.normalassistant.retrieval.RetrievalOptions;
import com.normalassistant.rerank.RerankOptions;

class RuntimeConfigServiceTest {

    private InMemoryRuntimeConfigRepository repository;
    private RuntimeConfigService service;

    @BeforeEach
    void setUp() {
        repository = new InMemoryRuntimeConfigRepository();
        service = new RuntimeConfigService(
                repository,
                new RetrievalOptions(10, 0.0, 30, 60),
                new RerankOptions(30, 5, 0.2),
                new ContextOptions(2000, 5));
    }

    @Test
    void shouldUseApplicationDefaultsWhenNoOverrides() {
        EffectiveParams params = service.resolve(1L);
        assertThat(params.denseTopK()).isEqualTo(10);
        assertThat(params.similarityThreshold()).isEqualTo(0.0);
        assertThat(params.keywordTopK()).isEqualTo(30);
        assertThat(params.rrfK()).isEqualTo(60);
        assertThat(params.candidateTopK()).isEqualTo(30);
        assertThat(params.rerankTopN()).isEqualTo(5);
        assertThat(params.rerankMinScore()).isEqualTo(0.2);
        assertThat(params.contextMaxTokens()).isEqualTo(2000);
        assertThat(params.contextMaxChunks()).isEqualTo(5);
        assertThat(params.userMaxTokens()).isZero();
        assertThat(params.conversationMaxTokens()).isZero();
    }

    @Test
    void shouldApplyGlobalAndConversationPrecedence() {
        service.upsertGlobal(Map.of(
                RuntimeConfigService.KEY_DENSE_TOP_K, "20",
                RuntimeConfigService.KEY_KEYWORD_TOP_K, "40",
                RuntimeConfigService.KEY_RRF_K, "50",
                RuntimeConfigService.KEY_CANDIDATE_TOP_K, "40",
                RuntimeConfigService.KEY_RERANK_TOP_N, "8",
                RuntimeConfigService.KEY_RERANK_MIN_SCORE, "0.25",
                RuntimeConfigService.KEY_CONTEXT_MAX_CHUNKS, "6"));
        service.upsertConversation(9L, Map.of(
                RuntimeConfigService.KEY_CANDIDATE_TOP_K, "25",
                RuntimeConfigService.KEY_RERANK_TOP_N, "4",
                RuntimeConfigService.KEY_RERANK_MIN_SCORE, "0.15",
                RuntimeConfigService.KEY_SIMILARITY_THRESHOLD, "0.35",
                RuntimeConfigService.KEY_USER_MAX_TOKENS, "5000"));

        EffectiveParams global = service.resolveGlobal();
        assertThat(global.denseTopK()).isEqualTo(20);
        assertThat(global.keywordTopK()).isEqualTo(40);
        assertThat(global.rrfK()).isEqualTo(50);
        assertThat(global.candidateTopK()).isEqualTo(40);
        assertThat(global.rerankTopN()).isEqualTo(8);
        assertThat(global.rerankMinScore()).isEqualTo(0.25);
        assertThat(global.contextMaxChunks()).isEqualTo(6);

        EffectiveParams local = service.resolve(9L);
        assertThat(local.candidateTopK()).isEqualTo(25);
        assertThat(local.rerankTopN()).isEqualTo(4);
        assertThat(local.rerankMinScore()).isEqualTo(0.15);
        assertThat(local.similarityThreshold()).isEqualTo(0.35);
        assertThat(local.contextMaxChunks()).isEqualTo(6);
        assertThat(local.userMaxTokens()).isEqualTo(5000);

        service.deleteConversationOverride(9L, RuntimeConfigService.KEY_SIMILARITY_THRESHOLD);
        assertThat(service.resolve(9L).similarityThreshold()).isEqualTo(0.0);
        assertThat(service.resolve(10L).candidateTopK()).isEqualTo(40);
    }

    @Test
    void shouldRejectUnknownKeyOutOfRangeAndInvalidCombination() {
        assertThatThrownBy(() -> service.upsertGlobal(Map.of("unknown.key", "1")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.upsertGlobal(Map.of(RuntimeConfigService.KEY_RERANK_TOP_N, "0")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.upsertGlobal(Map.of(RuntimeConfigService.KEY_SIMILARITY_THRESHOLD, "1.2")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.upsertGlobal(Map.of(RuntimeConfigService.KEY_RERANK_MIN_SCORE, "1.2")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.upsertGlobal(Map.of(RuntimeConfigService.KEY_RERANK_MIN_SCORE, "-0.1")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.upsertGlobal(Map.of(RuntimeConfigService.KEY_RERANK_TOP_N, "50")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("candidate_top_k");
        assertThatThrownBy(() -> service.upsertConversation(0L, Map.of(RuntimeConfigService.KEY_RERANK_TOP_N, "3")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldFallbackToDefaultsWhenStoredValueWasCorruptedManually() {
        repository.rows.put("global:0:" + RuntimeConfigService.KEY_DENSE_TOP_K, new RuntimeConfigEntry(
                1L, RuntimeConfigService.SCOPE_GLOBAL, 0L, "retrieval",
                RuntimeConfigService.KEY_DENSE_TOP_K, "not-a-number", LocalDateTime.now()));
        repository.rows.put("global:0:" + RuntimeConfigService.KEY_RERANK_TOP_N, new RuntimeConfigEntry(
                2L, RuntimeConfigService.SCOPE_GLOBAL, 0L, "rerank",
                RuntimeConfigService.KEY_RERANK_TOP_N, "99", LocalDateTime.now()));

        EffectiveParams params = service.resolve(1L);
        assertThat(params.denseTopK()).isEqualTo(10);
        assertThat(params.rerankTopN()).isEqualTo(5);
    }

    private static class InMemoryRuntimeConfigRepository implements RuntimeConfigRepository {

        private final Map<String, RuntimeConfigEntry> rows = new LinkedHashMap<>();
        private long seq;

        @Override
        public List<RuntimeConfigEntry> findAll() {
            return new ArrayList<>(rows.values());
        }

        @Override
        public List<RuntimeConfigEntry> findByScope(String scope, long scopeId) {
            return rows.values().stream()
                    .filter(e -> e.scope().equals(scope) && e.scopeId() == scopeId)
                    .toList();
        }

        @Override
        public Optional<RuntimeConfigEntry> findOne(String scope, long scopeId, String configKey) {
            return rows.values().stream()
                    .filter(e -> e.scope().equals(scope) && e.scopeId() == scopeId
                            && e.configKey().equals(configKey))
                    .findFirst();
        }

        @Override
        public void upsert(String scope, long scopeId, String configType, String configKey, String configValue) {
            String key = scope + ":" + scopeId + ":" + configKey;
            long id = rows.containsKey(key) ? rows.get(key).id() : ++seq;
            rows.put(key, new RuntimeConfigEntry(
                    id, scope, scopeId, configType, configKey, configValue, LocalDateTime.now()));
        }

        @Override
        public void delete(String scope, long scopeId, String configKey) {
            rows.remove(scope + ":" + scopeId + ":" + configKey);
        }
    }
}
