package com.normalassistant.config;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.normalassistant.document.chunk.JtokkitTokenCounter;
import com.normalassistant.document.chunk.TokenCounter;
import com.normalassistant.generation.ContextOptions;

/** 生成阶段配置：上下文预算、token 计数器与 ChatClient。 */
@Configuration
public class GenerationConfig {

    @Bean
    public ContextOptions contextOptions(
            @Value("${normalassistant.context.max-tokens:2000}") int maxTokens,
            @Value("${normalassistant.context.max-chunks:5}") int maxChunks) {
        return new ContextOptions(maxTokens, maxChunks);
    }

    @Bean
    public TokenCounter tokenCounter() {
        return new JtokkitTokenCounter();
    }

    @Bean
    public ChatClient chatClient(ChatClient.Builder chatClientBuilder) {
        return chatClientBuilder.build();
    }
}
