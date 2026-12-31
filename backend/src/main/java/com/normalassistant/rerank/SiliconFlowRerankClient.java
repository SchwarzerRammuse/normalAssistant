package com.normalassistant.rerank;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 硅基流动 OpenAI 风格 rerank HTTP 客户端。
 *
 * <p>Spring AI 2.1 没有内置 rerank 抽象，因此直接使用 Spring RestClient 调用 {baseUrl}/rerank，
 * 请求体与响应解析很薄，后续可以替换成其他 rerank 服务。</p>
 */
@Service
public class SiliconFlowRerankClient implements RerankClient {

    private static final Logger log = LoggerFactory.getLogger(SiliconFlowRerankClient.class);

    private final RerankProperties properties;
    private final RestClient restClient;

    public SiliconFlowRerankClient(RerankProperties properties) {
        this.properties = Objects.requireNonNull(properties, "properties 不能为空");
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(properties.connectTimeout());
        requestFactory.setReadTimeout(properties.readTimeout());
        this.restClient = RestClient.builder()
                .requestFactory(requestFactory)
                .build();
    }

    @Override
    public List<RerankItem> rerank(String query, List<String> documents, int topN) {
        if (query == null || query.isBlank()) {
            throw new IllegalArgumentException("rerank query 不能为空");
        }
        if (documents == null) {
            throw new IllegalArgumentException("rerank documents 不能为空");
        }
        if (topN <= 0) {
            throw new IllegalArgumentException("rerank topN 必须大于 0");
        }
        if (documents.isEmpty()) {
            return List.of();
        }
        if (properties.apiKey().isEmpty()) {
            throw new RerankException("未配置 rerank api key（RERANK_API_KEY 或 EMBEDDING_API_KEY）");
        }

        int effectiveTopN = Math.min(topN, documents.size());
        Map<String, Object> requestBody = new LinkedHashMap<>();
        requestBody.put("model", properties.model());
        requestBody.put("query", query.trim());
        requestBody.put("documents", documents);
        requestBody.put("top_n", effectiveTopN);

        long startNanos = System.nanoTime();
        String responseBody;
        try {
            responseBody = restClient.post()
                    .uri(properties.baseUrl() + "/rerank")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + properties.apiKey())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(requestBody)
                    .retrieve()
                    .body(String.class);
        } catch (RestClientResponseException ex) {
            throw new RerankException(
                    "rerank API 调用失败，HTTP 状态码=" + ex.getStatusCode().value(), ex);
        } catch (RuntimeException ex) {
            throw new RerankException("rerank API 调用失败", ex);
        }

        List<RerankItem> results = parseResponse(responseBody, documents.size(), effectiveTopN);
        long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000;
        log.info("rerank 完成：候选 {} 条，返回 {} 条，耗时 {} ms",
                documents.size(), results.size(), elapsedMs);
        return results;
    }

    private List<RerankItem> parseResponse(String responseBody, int documentCount, int topN) {
        if (responseBody == null || responseBody.isBlank()) {
            throw new RerankException("rerank API 返回空响应");
        }
        try {
            JsonNode root = JsonMapper.shared().readTree(responseBody);
            JsonNode resultsNode = root.path("results");
            if (!resultsNode.isArray()) {
                throw new RerankException("rerank API 响应缺少 results 数组");
            }
            Set<Integer> seenIndices = new HashSet<>();
            List<RerankItem> items = new ArrayList<>();
            for (JsonNode item : resultsNode) {
                JsonNode indexNode = item.path("index");
                JsonNode scoreNode = item.path("relevance_score");
                if (!indexNode.isNumber() || !scoreNode.isNumber()) {
                    throw new RerankException("rerank API 响应 item 缺少 index 或 relevance_score");
                }
                int index = indexNode.asInt();
                double score = scoreNode.asDouble();
                if (index < 0 || index >= documentCount) {
                    throw new RerankException("rerank 返回的 index 越界: " + index);
                }
                if (!seenIndices.add(index)) {
                    throw new RerankException("rerank 返回重复的 index: " + index);
                }
                items.add(new RerankItem(index, score));
            }
            items.sort(Comparator.comparingDouble(RerankItem::relevanceScore).reversed()
                    .thenComparingInt(RerankItem::index));
            if (items.size() > topN) {
                return List.copyOf(items.subList(0, topN));
            }
            return List.copyOf(items);
        } catch (RerankException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new RerankException("解析 rerank API 响应失败", ex);
        }
    }
}
