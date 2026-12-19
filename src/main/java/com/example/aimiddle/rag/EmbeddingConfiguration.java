package com.example.aimiddle.rag;

import com.example.aimiddle.config.AiProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Locale;

@Configuration
public class EmbeddingConfiguration {

    @Bean
    public EmbeddingProvider embeddingProvider(AiProperties properties, ObjectMapper objectMapper) {
        String provider = properties.getEmbedding().getProvider() == null
                ? "" : properties.getEmbedding().getProvider().trim().toLowerCase(Locale.ROOT);
        return switch (provider) {
            case "local" -> new LocalHashingEmbeddingProvider(properties.getEmbedding().getLocalDimensions());
            case "qwen" -> new QwenEmbeddingProvider(properties, objectMapper);
            default -> throw new IllegalStateException(
                    "不支持的 app.ai.embedding.provider=" + properties.getEmbedding().getProvider()
                            + "，可选值：local、qwen");
        };
    }
}
