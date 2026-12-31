package com.normalassistant.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.normalassistant.document.chunk.ChunkingOptions;
import com.normalassistant.document.chunk.DocumentChunker;

/** 文档切片配置。 */
@Configuration
public class ChunkingConfig {

    @Bean
    public ChunkingOptions chunkingOptions(
            @Value("${normalassistant.chunking.target-tokens:350}") int targetTokens,
            @Value("${normalassistant.chunking.max-tokens:500}") int maxTokens,
            @Value("${normalassistant.chunking.overlap-tokens:60}") int overlapTokens) {
        return new ChunkingOptions(targetTokens, maxTokens, overlapTokens);
    }

    @Bean
    public DocumentChunker documentChunker(ChunkingOptions options) {
        return new DocumentChunker(new com.normalassistant.document.chunk.JtokkitTokenCounter(), options);
    }
}
