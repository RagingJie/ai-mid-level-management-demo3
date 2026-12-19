package com.example.aimiddle.gateway;

import com.example.aimiddle.config.AiProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;

import java.util.Locale;

@Configuration
public class GatewayConfiguration {

    @Bean
    public AgentGateway agentGateway(AiProperties properties, ObjectMapper objectMapper) {
        String provider = properties.getProvider() == null
                ? "" : properties.getProvider().trim().toLowerCase(Locale.ROOT);
        if (provider.isEmpty() || "auto".equals(provider)) {
            provider = StringUtils.hasText(properties.getDeepseek().getApiKey()) ? "deepseek" : "mock";
        }
        return switch (provider) {
            case "mock" -> new MockAgentAdapter();
            case "deepseek" -> new DeepSeekAgentAdapter(properties, objectMapper);
            case "qwen" -> new QwenAgentAdapter(properties, objectMapper);
            default -> throw new IllegalStateException(
                    "不支持的 app.ai.provider=" + properties.getProvider()
                            + "，可选值：auto、mock、deepseek、qwen");
        };
    }
}
