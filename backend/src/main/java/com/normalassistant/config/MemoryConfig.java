package com.normalassistant.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.normalassistant.memory.MemoryOptions;

/** 短期记忆默认参数配置，放在 application.yml 的 normalassistant.memory 下。 */
@Configuration
public class MemoryConfig {

    @Bean
    public MemoryOptions memoryOptions(
            @Value("${normalassistant.memory.max-turns:6}") int maxTurns,
            @Value("${normalassistant.memory.max-tokens:1200}") int maxTokens) {
        return new MemoryOptions(maxTurns, maxTokens);
    }
}
