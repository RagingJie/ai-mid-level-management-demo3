package com.example.aimiddle.gateway;

import com.example.aimiddle.config.AiProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

class GatewayConfigurationTest {

    private final GatewayConfiguration configuration = new GatewayConfiguration();
    private final ObjectMapper objectMapper = new ObjectMapper();

    private AiProperties properties(String provider) {
        AiProperties properties = new AiProperties();
        properties.setProvider(provider);
        properties.getDeepseek().setBaseUrl("https://api.deepseek.com");
        properties.getDeepseek().setModel("deepseek-flash");
        properties.getQwen().setBaseUrl("https://dashscope.aliyuncs.com/compatible-mode/v1");
        properties.getQwen().setModel("qwen-plus");
        return properties;
    }

    @Test
    void autoUsesDeepSeekWhenKeyIsPresent() {
        AiProperties properties = properties("auto");
        properties.getDeepseek().setApiKey("test-key");
        AgentGateway gateway = configuration.agentGateway(properties, objectMapper);
        assertInstanceOf(DeepSeekAgentAdapter.class, gateway);
        assertEquals("deepseek", gateway.provider());
        assertEquals("deepseek-flash", gateway.model());
    }

    @Test
    void autoFallsBackToMockWithoutKey() {
        AgentGateway gateway = configuration.agentGateway(properties("auto"), objectMapper);
        assertInstanceOf(MockAgentAdapter.class, gateway);
        assertEquals("mock", gateway.provider());
    }

    @Test
    void explicitProviderOverridesAutoSelection() {
        AiProperties properties = properties("mock");
        properties.getDeepseek().setApiKey("test-key");
        assertInstanceOf(MockAgentAdapter.class, configuration.agentGateway(properties, objectMapper));

        AiProperties qwen = properties("qwen");
        qwen.getQwen().setApiKey("test-qwen-key");
        AgentGateway gateway = configuration.agentGateway(qwen, objectMapper);
        assertInstanceOf(QwenAgentAdapter.class, gateway);
        assertEquals("qwen", gateway.provider());
        assertEquals("qwen-plus", gateway.model());
    }

    @Test
    void rejectsUnknownProvider() {
        assertThrows(IllegalStateException.class,
                () -> configuration.agentGateway(properties("unknown"), objectMapper));
    }
}
