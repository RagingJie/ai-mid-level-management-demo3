package com.example.aimiddle.rag;

import com.example.aimiddle.config.AiProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Locale;

/**
 * Embedding 提供方的 Spring 装配入口，用配置决定注入哪一个可插拔实现。
 * 读取 {@code app.ai.embedding.provider}（默认 {@code local}，忽略首尾空白和英文大小写）：
 * {@code local} 创建本地哈希向量化器并传入配置的维度；{@code qwen} 创建远程适配器，
 * 要求 Qwen 地址、密钥和 Embedding 模型名均为非空文本；其他值会在创建 Bean 时直接失败。
 */
@Configuration
public class EmbeddingConfiguration {

    /**
     * 按配置创建唯一的 {@link EmbeddingProvider} Bean，供文档向量化和查询向量化共同使用。
     *
     * @param properties AI 配置，提供提供方名称、本地向量维度和 Qwen 连接参数
     * @param objectMapper Jackson 对象映射器，交给 Qwen 适配器解析远程响应
     * @return 选中的向量化实现：本地哈希实现或 Qwen 远程实现
     * @throws IllegalStateException 提供方名称不是 {@code local} 或 {@code qwen}，
     *         或创建 Qwen 适配器时缺少必要配置
     */
    @Bean
    public EmbeddingProvider embeddingProvider(AiProperties properties, ObjectMapper objectMapper) {
        String provider = properties.getEmbedding().getProvider() == null
                ? "" : properties.getEmbedding().getProvider().trim().toLowerCase(Locale.ROOT); // 规范化后的提供方名称，空值按空串处理
        return switch (provider) {
            // 本地实现不发起远程请求，使用 app.ai.embedding.local-dimensions 指定的向量维度。
            case "local" -> new LocalHashingEmbeddingProvider(properties.getEmbedding().getLocalDimensions());
            // Qwen 适配器会校验连接配置，并通过 HTTP 调用兼容 OpenAI 协议的向量接口。
            case "qwen" -> new QwenEmbeddingProvider(properties, objectMapper);
            // 配置拼写错误时尽早启动失败，避免到上传或检索时才暴露问题。
            default -> throw new IllegalStateException(
                    "不支持的 app.ai.embedding.provider=" + properties.getEmbedding().getProvider()
                            + "，可选值：local、qwen");
        };
    }
}
