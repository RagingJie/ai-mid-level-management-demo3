package com.example.aimiddle.gateway;

import com.example.aimiddle.config.AiProperties;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Qwen（通义千问）底座适配器。
 * <p>
 * 通过 DashScope 的 OpenAI 兼容模式接入，因此只需要固定底座标识为 qwen，
 * 并传入 app.ai.qwen 配置；具体的 HTTP 调用、响应解析与错误映射全部复用
 * {@link OpenAiCompatibleAgentAdapter}。
 */
public class QwenAgentAdapter extends OpenAiCompatibleAgentAdapter {

    /**
     * 创建 Qwen 适配器。
     *
     * @param properties AI 配置，从中读取 qwen 的 base-url、api-key、model 以及超时和默认采样参数
     * @param objectMapper Jackson 对象映射器，用于解析上游响应与错误体
     */
    public QwenAgentAdapter(AiProperties properties, ObjectMapper objectMapper) {
        super("qwen", properties.getQwen(), properties, objectMapper);
    }
}
