package com.example.aimiddle.gateway;

/**
 * 不访问外网的模拟底座，用于离线演示和自动化测试。
 */
public class MockAgentAdapter implements AgentGateway {

    /** 模拟底座固定返回的回复文本，便于调用方直观识别当前使用的是 mock。 */
    public static final String MOCK_REPLY = "【MOCK】调用成功。这是模拟底座的固定回答，未调用真实大模型。";

    /**
     * 返回固定模拟回复，不做任何网络调用。
     *
     * @param request 对话请求；模拟底座忽略其内容，始终返回固定回答
     * @return 携带固定回答、stop 结束原因与零 Token 用量的回复
     */
    @Override
    public AgentReply chat(AgentRequest request) {
        // 起始时间（纳秒），用于计算本次调用的毫秒耗时
        long started = System.nanoTime();
        // 耗时（毫秒）：只统计本地构造回复的极短时间，因此通常接近 0
        long latencyMs = (System.nanoTime() - started) / 1_000_000;
        return new AgentReply(provider(), model(), MOCK_REPLY, "stop", TokenUsage.zero(), latencyMs);
    }

    /**
     * 返回底座标识 mock。
     *
     * @return 固定字符串 mock
     */
    @Override
    public String provider() {
        return "mock";
    }

    /**
     * 返回模拟模型名 mock-model。
     *
     * @return 固定字符串 mock-model
     */
    @Override
    public String model() {
        return "mock-model";
    }
}
