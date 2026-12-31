package com.normalassistant.runtime;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.normalassistant.generation.ContextOptions;
import com.normalassistant.retrieval.RetrievalOptions;
import com.normalassistant.rerank.RerankOptions;

/**
 * 运行参数管理：application.yml 提供默认值，runtime_config 的 global 覆盖默认值，
 * conversation 覆盖在 global 之上（local 优先）。
 *
 * <p>已知 key 有严格校验；如果数据库里出现被手工改坏的值，读取时回退到默认值并记录 WARN。</p>
 */
@Service
public class RuntimeConfigService implements RuntimeParamProvider {

    private static final Logger log = LoggerFactory.getLogger(RuntimeConfigService.class);

    public static final String SCOPE_GLOBAL = "global";
    public static final String SCOPE_CONVERSATION = "conversation";
    public static final long GLOBAL_SCOPE_ID = 0L;

    public static final String KEY_DENSE_TOP_K = "retrieval.top_k";
    public static final String KEY_SIMILARITY_THRESHOLD = "retrieval.similarity_threshold";
    public static final String KEY_KEYWORD_TOP_K = "retrieval.keyword_top_k";
    public static final String KEY_RRF_K = "retrieval.rrf_k";
    public static final String KEY_CANDIDATE_TOP_K = "rerank.candidate_top_k";
    public static final String KEY_RERANK_TOP_N = "rerank.top_n";
    public static final String KEY_RERANK_MIN_SCORE = "rerank.min_score";
    public static final String KEY_CONTEXT_MAX_TOKENS = "context.max_tokens";
    public static final String KEY_CONTEXT_MAX_CHUNKS = "context.max_chunks";
    public static final String KEY_USER_MAX_TOKENS = "quota.user_max_tokens";
    public static final String KEY_CONVERSATION_MAX_TOKENS = "quota.conversation_max_tokens";

    public record Definition(
            String key,
            String configType,
            String valueType,
            String defaultValue,
            String description,
            double min,
            double max) {
    }

    private final RuntimeConfigRepository repository;
    private final RetrievalOptions retrievalDefaults;
    private final RerankOptions rerankDefaults;
    private final ContextOptions contextDefaults;
    private final Map<String, Definition> definitions;

    public RuntimeConfigService(
            RuntimeConfigRepository repository,
            RetrievalOptions retrievalDefaults,
            RerankOptions rerankDefaults,
            ContextOptions contextDefaults) {
        this.repository = Objects.requireNonNull(repository, "repository 不能为空");
        this.retrievalDefaults = Objects.requireNonNull(retrievalDefaults, "retrievalDefaults 不能为空");
        this.rerankDefaults = Objects.requireNonNull(rerankDefaults, "rerankDefaults 不能为空");
        this.contextDefaults = Objects.requireNonNull(contextDefaults, "contextDefaults 不能为空");

        Map<String, Definition> map = new LinkedHashMap<>();
        add(map, new Definition(
                KEY_DENSE_TOP_K, "retrieval", "int",
                String.valueOf(retrievalDefaults.topK()),
                "dense 向量召回候选数 top_k", 1, 200));
        add(map, new Definition(
                KEY_SIMILARITY_THRESHOLD, "retrieval", "double",
                String.valueOf(retrievalDefaults.similarityThreshold()),
                "向量召回相似度阈值（0~1）", 0, 1));
        add(map, new Definition(
                KEY_KEYWORD_TOP_K, "retrieval", "int",
                String.valueOf(retrievalDefaults.keywordTopK()),
                "MySQL 全文关键词召回候选数 keyword_top_k", 1, 200));
        add(map, new Definition(
                KEY_RRF_K, "retrieval", "int",
                String.valueOf(retrievalDefaults.rrfK()),
                "RRF 融合公式中的常数 k", 1, 1000));
        add(map, new Definition(
                KEY_CANDIDATE_TOP_K, "rerank", "int",
                String.valueOf(rerankDefaults.candidateTopK()),
                "RRF 融合后进入 rerank 的候选数 candidate_top_k", 1, 200));
        add(map, new Definition(
                KEY_RERANK_TOP_N, "rerank", "int",
                String.valueOf(rerankDefaults.topN()),
                "rerank 精排后保留条数 top_n（不能大于 candidate_top_k）", 1, 100));
        add(map, new Definition(
                KEY_RERANK_MIN_SCORE, "rerank", "double",
                String.valueOf(rerankDefaults.minScore()),
                "rerank 最低相关度阈值（低于该分丢弃，0 表示关闭）", 0, 1));
        add(map, new Definition(
                KEY_CONTEXT_MAX_TOKENS, "context", "int",
                String.valueOf(contextDefaults.maxTokens()),
                "送入大模型的上下文 token 预算", 1, 20000));
        add(map, new Definition(
                KEY_CONTEXT_MAX_CHUNKS, "context", "int",
                String.valueOf(contextDefaults.maxChunks()),
                "送入大模型的最大切片数", 1, 20));
        add(map, new Definition(
                KEY_USER_MAX_TOKENS, "quota", "long", "0",
                "单用户累计 token 上限，0 表示不限制", 0, 1_000_000_000L));
        add(map, new Definition(
                KEY_CONVERSATION_MAX_TOKENS, "quota", "long", "0",
                "单会话累计 token 上限，0 表示不限制", 0, 1_000_000_000L));
        this.definitions = Map.copyOf(map);
    }

    private static void add(Map<String, Definition> map, Definition definition) {
        map.put(definition.key(), definition);
    }

    public List<Definition> definitions() {
        return new ArrayList<>(definitions.values());
    }

    public List<RuntimeConfigEntry> listAll() {
        return repository.findAll();
    }

    public List<RuntimeConfigEntry> listGlobal() {
        return repository.findByScope(SCOPE_GLOBAL, GLOBAL_SCOPE_ID);
    }

    public List<RuntimeConfigEntry> listConversationOverrides(long conversationId) {
        if (conversationId <= 0) {
            throw new IllegalArgumentException("conversationId 必须大于 0");
        }
        return repository.findByScope(SCOPE_CONVERSATION, conversationId);
    }

    @Transactional
    public void upsertGlobal(Map<String, String> values) {
        validatePatch(values);
        Map<String, String> merged = currentValues(SCOPE_GLOBAL, GLOBAL_SCOPE_ID);
        merged.putAll(values);
        validateMerged(merged);
        for (Map.Entry<String, String> entry : values.entrySet()) {
            Definition definition = definitions.get(entry.getKey());
            repository.upsert(
                    SCOPE_GLOBAL, GLOBAL_SCOPE_ID, definition.configType(),
                    definition.key(), normalizeValue(definition, entry.getValue()));
        }
    }

    @Transactional
    public void upsertConversation(long conversationId, Map<String, String> values) {
        if (conversationId <= 0) {
            throw new IllegalArgumentException("conversationId 必须大于 0");
        }
        validatePatch(values);
        Map<String, String> merged = currentValues(SCOPE_GLOBAL, GLOBAL_SCOPE_ID);
        merged.putAll(currentValues(SCOPE_CONVERSATION, conversationId));
        merged.putAll(values);
        validateMerged(merged);
        for (Map.Entry<String, String> entry : values.entrySet()) {
            Definition definition = definitions.get(entry.getKey());
            repository.upsert(
                    SCOPE_CONVERSATION, conversationId, definition.configType(),
                    definition.key(), normalizeValue(definition, entry.getValue()));
        }
    }

    public void deleteGlobalOverride(String key) {
        validateKey(key);
        repository.delete(SCOPE_GLOBAL, GLOBAL_SCOPE_ID, key);
    }

    public void deleteConversationOverride(long conversationId, String key) {
        if (conversationId <= 0) {
            throw new IllegalArgumentException("conversationId 必须大于 0");
        }
        validateKey(key);
        repository.delete(SCOPE_CONVERSATION, conversationId, key);
    }

    @Override
    public EffectiveParams resolve(long conversationId) {
        Map<String, String> values = currentValues(SCOPE_GLOBAL, GLOBAL_SCOPE_ID);
        if (conversationId > 0) {
            values.putAll(currentValues(SCOPE_CONVERSATION, conversationId));
        }
        return parseEffective(values);
    }

    /** 用于评测：直接使用当前 global 生效参数，不叠加会话覆盖。 */
    public EffectiveParams resolveGlobal() {
        return resolve(0L);
    }

    private Map<String, String> currentValues(String scope, long scopeId) {
        Map<String, String> result = new LinkedHashMap<>();
        for (RuntimeConfigEntry entry : repository.findByScope(scope, scopeId)) {
            result.put(entry.configKey(), entry.configValue());
        }
        return result;
    }

    private EffectiveParams parseEffective(Map<String, String> values) {
        Map<String, String> defaults = defaultValues();
        int denseTopK = parseInt(values, defaults, KEY_DENSE_TOP_K);
        double threshold = parseDouble(values, defaults, KEY_SIMILARITY_THRESHOLD);
        int keywordTopK = parseInt(values, defaults, KEY_KEYWORD_TOP_K);
        int rrfK = parseInt(values, defaults, KEY_RRF_K);
        int candidateTopK = parseInt(values, defaults, KEY_CANDIDATE_TOP_K);
        int topN = parseInt(values, defaults, KEY_RERANK_TOP_N);
        double rerankMinScore = parseDouble(values, defaults, KEY_RERANK_MIN_SCORE);
        int maxTokens = parseInt(values, defaults, KEY_CONTEXT_MAX_TOKENS);
        int maxChunks = parseInt(values, defaults, KEY_CONTEXT_MAX_CHUNKS);
        long userQuota = parseLong(values, defaults, KEY_USER_MAX_TOKENS);
        long conversationQuota = parseLong(values, defaults, KEY_CONVERSATION_MAX_TOKENS);

        if (topN > candidateTopK) {
            log.warn("runtime_config 中 rerank.top_n={} 大于 rerank.candidate_top_k={}，已回退为默认值",
                    topN, candidateTopK);
            candidateTopK = Integer.parseInt(defaults.get(KEY_CANDIDATE_TOP_K));
            topN = Math.min(Integer.parseInt(defaults.get(KEY_RERANK_TOP_N)), candidateTopK);
        }
        try {
            return new EffectiveParams(
                    denseTopK, threshold, keywordTopK, rrfK, candidateTopK, topN,
                    rerankMinScore, maxTokens, maxChunks, userQuota, conversationQuota);
        } catch (IllegalArgumentException ex) {
            log.warn("runtime_config 参数不合法，回退默认值：{}", ex.getMessage());
            return defaultEffective();
        }
    }

    private EffectiveParams defaultEffective() {
        return new EffectiveParams(
                retrievalDefaults.topK(),
                retrievalDefaults.similarityThreshold(),
                retrievalDefaults.keywordTopK(),
                retrievalDefaults.rrfK(),
                rerankDefaults.candidateTopK(),
                rerankDefaults.topN(),
                rerankDefaults.minScore(),
                contextDefaults.maxTokens(),
                contextDefaults.maxChunks(),
                0, 0);
    }

    private Map<String, String> defaultValues() {
        EffectiveParams defaults = defaultEffective();
        Map<String, String> result = new LinkedHashMap<>();
        result.put(KEY_DENSE_TOP_K, String.valueOf(defaults.denseTopK()));
        result.put(KEY_SIMILARITY_THRESHOLD, String.valueOf(defaults.similarityThreshold()));
        result.put(KEY_KEYWORD_TOP_K, String.valueOf(defaults.keywordTopK()));
        result.put(KEY_RRF_K, String.valueOf(defaults.rrfK()));
        result.put(KEY_CANDIDATE_TOP_K, String.valueOf(defaults.candidateTopK()));
        result.put(KEY_RERANK_TOP_N, String.valueOf(defaults.rerankTopN()));
        result.put(KEY_RERANK_MIN_SCORE, String.valueOf(defaults.rerankMinScore()));
        result.put(KEY_CONTEXT_MAX_TOKENS, String.valueOf(defaults.contextMaxTokens()));
        result.put(KEY_CONTEXT_MAX_CHUNKS, String.valueOf(defaults.contextMaxChunks()));
        result.put(KEY_USER_MAX_TOKENS, "0");
        result.put(KEY_CONVERSATION_MAX_TOKENS, "0");
        return result;
    }

    private void validatePatch(Map<String, String> values) {
        if (values == null || values.isEmpty()) {
            throw new IllegalArgumentException("参数列表不能为空");
        }
        for (Map.Entry<String, String> entry : values.entrySet()) {
            Definition definition = validateKey(entry.getKey());
            parseValue(definition, entry.getValue());
        }
    }

    private Definition validateKey(String key) {
        Definition definition = definitions.get(key);
        if (definition == null) {
            throw new IllegalArgumentException("未知参数 key: " + key);
        }
        return definition;
    }

    private void validateMerged(Map<String, String> merged) {
        parseEffective(merged);
        Map<String, String> checked = new LinkedHashMap<>(defaultValues());
        checked.putAll(merged);
        int candidateTopK;
        int topN;
        try {
            candidateTopK = Integer.parseInt(checked.get(KEY_CANDIDATE_TOP_K));
            topN = Integer.parseInt(checked.get(KEY_RERANK_TOP_N));
        } catch (NumberFormatException ex) {
            return;
        }
        if (topN > candidateTopK) {
            throw new IllegalArgumentException("rerank.top_n 不能大于 rerank.candidate_top_k");
        }
    }

    private String normalizeValue(Definition definition, String rawValue) {
        Object parsed = parseValue(definition, rawValue);
        return String.valueOf(parsed);
    }

    private Object parseValue(Definition definition, String rawValue) {
        if (rawValue == null || rawValue.isBlank()) {
            throw new IllegalArgumentException(definition.key() + " 不能为空");
        }
        try {
            return switch (definition.valueType()) {
                case "int" -> {
                    int value = Integer.parseInt(rawValue.trim());
                    checkRange(definition, value);
                    yield value;
                }
                case "long" -> {
                    long value = Long.parseLong(rawValue.trim());
                    checkRange(definition, value);
                    yield value;
                }
                case "double" -> {
                    double value = Double.parseDouble(rawValue.trim());
                    checkRange(definition, value);
                    yield value;
                }
                default -> throw new IllegalStateException("未知值类型: " + definition.valueType());
            };
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException(definition.key() + " 必须是数字");
        }
    }

    private static void checkRange(Definition definition, double value) {
        if (Double.isNaN(value) || value < definition.min() || value > definition.max()) {
            throw new IllegalArgumentException(
                    definition.key() + " 必须在 [" + trimNumber(definition.min())
                            + ", " + trimNumber(definition.max()) + "] 范围内");
        }
    }

    private static String trimNumber(double value) {
        return value == Math.rint(value) ? String.valueOf((long) value) : String.valueOf(value);
    }

    private int parseInt(Map<String, String> values, Map<String, String> defaults, String key) {
        Definition definition = definitions.get(key);
        String raw = values.getOrDefault(key, defaults.get(key));
        try {
            return (Integer) parseValue(definition, raw);
        } catch (IllegalArgumentException ex) {
            log.warn("runtime_config {}={} 无效，使用默认值 {}", key, raw, defaults.get(key));
            return (Integer) parseValue(definition, defaults.get(key));
        }
    }

    private double parseDouble(Map<String, String> values, Map<String, String> defaults, String key) {
        Definition definition = definitions.get(key);
        String raw = values.getOrDefault(key, defaults.get(key));
        try {
            return (Double) parseValue(definition, raw);
        } catch (IllegalArgumentException ex) {
            log.warn("runtime_config {}={} 无效，使用默认值 {}", key, raw, defaults.get(key));
            return (Double) parseValue(definition, defaults.get(key));
        }
    }

    private long parseLong(Map<String, String> values, Map<String, String> defaults, String key) {
        Definition definition = definitions.get(key);
        String raw = values.getOrDefault(key, defaults.get(key));
        try {
            return (Long) parseValue(definition, raw);
        } catch (IllegalArgumentException ex) {
            log.warn("runtime_config {}={} 无效，使用默认值 {}", key, raw, defaults.get(key));
            return (Long) parseValue(definition, defaults.get(key));
        }
    }

    public Set<String> knownKeys() {
        return definitions.keySet();
    }
}
