package com.normalassistant.indexing;

import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/** 通过 Qdrant HTTP API 做管理操作：按 payload 过滤删除向量点、更新集合 HNSW 参数。 */
@Component
public class QdrantAdminClient {

    private final RestClient restClient;
    private final String collection;

    public QdrantAdminClient(
            @Value("${normalassistant.qdrant.http-base-url:http://127.0.0.1:6333}") String baseUrl,
            @Value("${spring.ai.vectorstore.qdrant.collection-name:normal_assistant_chunks}") String collection) {
        this.restClient = RestClient.builder().baseUrl(baseUrl).build();
        this.collection = collection;
    }

    public void deleteDocumentPoints(long documentId) {
        deleteByMatch("document_id", Math.toIntExact(documentId), "documentId=" + documentId);
    }

    public void deleteVersionPoints(long versionId) {
        deleteByMatch("version_id", Math.toIntExact(versionId), "versionId=" + versionId);
    }

    public void updateHnsw(int m, int efConstruct) {
        Map<String, Object> body = Map.of(
                "hnsw_config", Map.of("m", m, "ef_construct", efConstruct));
        try {
            restClient.patch()
                    .uri("/collections/{collection}", collection)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RuntimeException ex) {
            throw new QdrantAdminException("更新 Qdrant HNSW 配置失败", ex);
        }
    }

    private void deleteByMatch(String key, int value, String description) {
        Map<String, Object> filter = Map.of(
                "must", List.of(Map.of(
                        "key", key,
                        "match", Map.of("value", value))));
        try {
            restClient.post()
                    .uri("/collections/{collection}/points/delete?wait=true", collection)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("filter", filter))
                    .retrieve()
                    .toBodilessEntity();
        } catch (RuntimeException ex) {
            throw new QdrantAdminException("删除 Qdrant 向量点失败：" + description, ex);
        }
    }
}
