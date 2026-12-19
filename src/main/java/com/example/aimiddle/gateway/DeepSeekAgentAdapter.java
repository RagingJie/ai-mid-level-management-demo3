package com.example.aimiddle.gateway;

import com.example.aimiddle.config.AiProperties;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * DeepSeek 底座适配器。
 * <p>
 * DeepSeek 提供 OpenAI Chat Completions 兼容接口，因此这里只需要固定底座标识为 deepseek，
 * 并传入 app.ai.deepseek 配置；具体的 HTTP 调用、响应解析与错误映射全部复用
 * {@link OpenAiCompatibleAgentAdapter}。
 */
public class DeepSeekAgentAdapter extends OpenAiCompatibleAgentAdapter {

    /**
     * 创建 DeepSeek 适配器。
     *
     * @param properties AI 配置，从中读取 deepseek 的 base-url、api-key、model 以及超时和默认采样参数
     * @param objectMapper Jackson 对象映射器，用于解析上游响应与错误体
     */
    public DeepSeekAgentAdapter(AiProperties properties, ObjectMapper objectMapper) {
        super("deepseek", properties.getDeepseek(), properties, objectMapper);
    }
}
