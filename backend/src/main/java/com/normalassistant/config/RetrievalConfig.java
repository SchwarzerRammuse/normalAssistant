package com.normalassistant.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.normalassistant.retrieval.RetrievalOptions;

/** 检索默认参数配置，放在 application.yml 的 normalassistant.retrieval 下。 */
@Configuration
public class RetrievalConfig {

    @Bean
    public RetrievalOptions retrievalOptions(
            @Value("${normalassistant.retrieval.top-k:10}") int topK,
            @Value("${normalassistant.retrieval.similarity-threshold:0.0}") double similarityThreshold,
            @Value("${normalassistant.retrieval.keyword-top-k:30}") int keywordTopK,
            @Value("${normalassistant.retrieval.rrf-k:60}") int rrfK) {
        return new RetrievalOptions(topK, similarityThreshold, keywordTopK, rrfK);
    }
}
