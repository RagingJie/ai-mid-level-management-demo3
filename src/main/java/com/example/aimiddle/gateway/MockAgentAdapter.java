package com.example.aimiddle.gateway;

/**
 * 不访问外网的模拟底座，用于离线演示和自动化测试。
 */
public class MockAgentAdapter implements AgentGateway {

    public static final String MOCK_REPLY = "【MOCK】调用成功。这是模拟底座的固定回答，未调用真实大模型。";

    @Override
    public AgentReply chat(AgentRequest request) {
        long started = System.nanoTime();
        long latencyMs = (System.nanoTime() - started) / 1_000_000;
        return new AgentReply(provider(), model(), MOCK_REPLY, "stop", TokenUsage.zero(), latencyMs);
    }

    @Override
    public String provider() {
        return "mock";
    }

    @Override
    public String model() {
        return "mock-model";
    }
}
