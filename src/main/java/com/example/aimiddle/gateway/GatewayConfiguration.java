package com.example.aimiddle.gateway;

import com.example.aimiddle.config.AiProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;

import java.util.Locale;

/**
 * AI 底座装配配置：根据 app.ai.provider 选择并创建 {@link AgentGateway} Bean。
 * <p>
 * provider 为空或 auto 时，配置了 DeepSeek API Key 就选择 deepseek，否则退回离线 mock；
 * 显式指定的 mock、deepseek、qwen 会被归一化（去空白、转小写）后再匹配。
 */
@Configuration
public class GatewayConfiguration {

    /**
     * 创建 AgentGateway Bean。
     *
     * @param properties AI 配置，提供 provider 以及各底座的连接配置
     * @param objectMapper Jackson 对象映射器，交给兼容 OpenAI 协议的适配器解析响应
     * @return 按 provider 选中的适配器实例
     * @throws IllegalStateException provider 不在支持列表中时抛出，提示可选值
     */
    @Bean
    public AgentGateway agentGateway(AiProperties properties, ObjectMapper objectMapper) {
        // 归一化 provider：null 视为空串，再去掉首尾空白并转为小写，避免大小写或空格导致匹配失败
        String provider = properties.getProvider() == null
                ? "" : properties.getProvider().trim().toLowerCase(Locale.ROOT);
        if (provider.isEmpty() || "auto".equals(provider)) {
            // auto 模式：有 DeepSeek API Key 就走 deepseek，否则使用不访问外网的 mock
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
