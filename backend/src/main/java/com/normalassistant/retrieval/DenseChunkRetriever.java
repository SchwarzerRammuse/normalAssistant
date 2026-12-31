package com.normalassistant.retrieval;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder.Op;
import org.springframework.stereotype.Service;

import com.normalassistant.document.repository.DocumentRepository;

/**
 * 基于 Spring AI VectorStore 的 dense 向量召回。
 *
 * <p>所有查询都必须限定在文档当前 active_version_id 对应的 version_id 集合内；
 * normal 用户额外附加 (visibility == "PUBLIC" OR owner_user_id == 当前用户) 权限过滤，
 * admin 不附加权限条件。这样旧版本即使残留向量也无法被检索到，同时预留私有文档可见性。</p>
 */
@Service
public class DenseChunkRetriever {

    private static final Logger log = LoggerFactory.getLogger(DenseChunkRetriever.class);

    private final VectorStore vectorStore;
    private final DocumentRepository documentRepository;

    public DenseChunkRetriever(VectorStore vectorStore, DocumentRepository documentRepository) {
        this.vectorStore = Objects.requireNonNull(vectorStore, "vectorStore 不能为空");
        this.documentRepository = Objects.requireNonNull(documentRepository, "documentRepository 不能为空");
    }

    public List<RetrievedChunk> search(RetrievalRequest request) {
        Objects.requireNonNull(request, "request 不能为空");
        List<Long> activeVersionIds = documentRepository.findActiveVersionIds();
        if (activeVersionIds == null || activeVersionIds.isEmpty()) {
            log.info("没有任何 active 文档版本，跳过向量召回");
            return List.of();
        }

        SearchRequest searchRequest = SearchRequest.builder()
                .query(request.query())
                .topK(request.topK())
                .similarityThreshold(request.similarityThreshold())
                .filterExpression(buildAccessFilter(activeVersionIds, request.scope()))
                .build();

        List<Document> documents;
        try {
            documents = vectorStore.similaritySearch(searchRequest);
        } catch (RuntimeException ex) {
            throw new RetrievalException("向量召回失败，topK=" + request.topK(), ex);
        }
        if (documents == null || documents.isEmpty()) {
            log.info("向量召回无结果：topK={}，admin={}", request.topK(), request.scope().admin());
            return List.of();
        }

        List<RetrievedChunk> results = documents.stream()
                .map(this::toRetrievedChunk)
                .toList();
        log.info("向量召回完成：topK={}，命中={}，activeVersions={}，admin={}",
                request.topK(), results.size(), activeVersionIds.size(), request.scope().admin());
        return results;
    }

    /** version_id IN activeVersionIds AND (admin ? true : visibility == PUBLIC OR owner_user_id == currentUser)。 */
    static Filter.Expression buildAccessFilter(List<Long> activeVersionIds, DocumentAccessScope scope) {
        if (activeVersionIds == null || activeVersionIds.isEmpty()) {
            throw new IllegalArgumentException("activeVersionIds 不能为空");
        }
        Objects.requireNonNull(scope, "scope 不能为空");
        FilterExpressionBuilder builder = new FilterExpressionBuilder();
        // 必须显式声明为 List<Object>：Builder.in 的固定参数重载是 in(String, List<Object>)，
        // 传入 List<Integer> 时 Java 会误选 varargs 重载，把整个 list 当成单个元素包一层。
        List<Object> versionIds = new ArrayList<>(activeVersionIds.size());
        for (Long id : activeVersionIds) {
            versionIds.add(Math.toIntExact(id));
        }
        Op combined = builder.in("version_id", versionIds);
        if (!scope.admin()) {
            Op visible = builder.or(
                    builder.eq("visibility", "PUBLIC"),
                    builder.eq("owner_user_id", Math.toIntExact(scope.userId())));
            combined = builder.and(combined, visible);
        }
        return builder.group(combined).build();
    }

    private RetrievedChunk toRetrievedChunk(Document document) {
        Map<String, Object> metadata = document.getMetadata();
        try {
            double score = document.getScore() == null ? 0.0 : document.getScore();
            return new RetrievedChunk(
                    document.getId(),
                    longValue(metadata, "chunk_id"),
                    longValue(metadata, "document_id"),
                    longValue(metadata, "version_id"),
                    (int) longValue(metadata, "chunk_index"),
                    document.getText(),
                    (int) longValue(metadata, "token_count"),
                    stringValue(metadata.get("heading_path")),
                    stringValueOrDefault(metadata.get("visibility"), "PUBLIC"),
                    longValueOrDefault(metadata, "owner_user_id", 0L),
                    score);
        } catch (RuntimeException ex) {
            throw new RetrievalException("Qdrant 返回切片元数据不合法，pointId=" + document.getId(), ex);
        }
    }

    private static long longValue(Map<String, Object> metadata, String key) {
        Object value = metadata.get(key);
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value instanceof String text) {
            try {
                return Long.parseLong(text.trim());
            } catch (NumberFormatException ignored) {
                // fall through to error below
            }
        }
        throw new IllegalStateException("缺少数值元数据字段: " + key);
    }

    private static long longValueOrDefault(Map<String, Object> metadata, String key, long defaultValue) {
        Object value = metadata.get(key);
        if (value == null || (value instanceof String text && text.isBlank())) {
            return defaultValue;
        }
        return longValue(metadata, key);
    }

    private static String stringValue(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private static String stringValueOrDefault(Object value, String defaultValue) {
        if (value == null) {
            return defaultValue;
        }
        String text = String.valueOf(value);
        return text.isBlank() ? defaultValue : text;
    }
}
