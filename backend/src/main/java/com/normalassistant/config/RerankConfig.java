package com.normalassistant.config;

import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.normalassistant.rerank.RerankOptions;
import com.normalassistant.rerank.RerankProperties;

/** rerank 服务与检索流水线参数配置，放在 application.yml 的 normalassistant.rerank 下。 */
@Configuration
public class RerankConfig {

    @Bean
    public RerankProperties rerankProperties(
            @Value("${normalassistant.rerank.base-url:https://api.siliconflow.cn/v1}") String baseUrl,
            @Value("${normalassistant.rerank.api-key:${EMBEDDING_API_KEY:}}") String apiKey,
            @Value("${normalassistant.rerank.model:BAAI/bge-reranker-v2-m3}") String model,
            @Value("${normalassistant.rerank.connect-timeout-ms:5000}") long connectTimeoutMs,
            @Value("${normalassistant.rerank.read-timeout-ms:30000}") long readTimeoutMs) {
        return new RerankProperties(
                baseUrl,
                apiKey,
                model,
                Duration.ofMillis(connectTimeoutMs),
                Duration.ofMillis(readTimeoutMs));
    }

    @Bean
    public RerankOptions rerankOptions(
            @Value("${normalassistant.rerank.candidate-top-k:30}") int candidateTopK,
            @Value("${normalassistant.rerank.top-n:5}") int topN,
            @Value("${normalassistant.rerank.min-score:0.2}") double minScore) {
        return new RerankOptions(candidateTopK, topN, minScore);
    }
}
