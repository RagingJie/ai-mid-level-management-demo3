package com.example.aimiddle.gateway;

/**
 * 统一 Agent 调用接口（适配器边界）。
 * <p>
 * 上层业务（如对话、RAG 问答）只依赖本接口，不感知具体底座的协议细节；
 * 不同底座通过实现类接入：{@link MockAgentAdapter} 用于离线模拟，
 * {@link DeepSeekAgentAdapter}、{@link QwenAgentAdapter} 复用
 * {@link OpenAiCompatibleAgentAdapter} 完成 OpenAI 兼容协议的 HTTP 调用与响应解析。
 */
public interface AgentGateway {

    /**
     * 发起一次对话补全请求。
     *
     * @param request 统一对话请求，包含消息列表以及可选的 temperature、maxTokens
     * @return 底座返回的统一回复，包含正文、结束原因、Token 用量和耗时
     */
    AgentReply chat(AgentRequest request);

    /**
     * 返回当前适配器对应的底座标识。
     *
     * @return 底座名称，例如 mock、deepseek、qwen
     */
    String provider();

    /**
     * 返回当前适配器使用的模型名称。
     *
     * @return 模型名；模拟底座返回固定的 mock-model
     */
    String model();
}
