package com.example.aimiddle.gateway;

import com.example.aimiddle.config.AiProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * {@link GatewayConfiguration} 的单元测试：验证按配置选择 AI 底座（{@link AgentGateway} 实现）的规则。
 *
 * <p>测试直接调用真实的 {@code agentGateway} 工厂方法，不启动 Spring 容器，也不访问网络；
 * 使用真实的 {@link AiProperties} 构造 provider、API Key、模型等配置，并把真实的
 * {@link ObjectMapper} 作为依赖传入。覆盖范围：auto 模式按 DeepSeek API Key 是否存在
 * 选择 DeepSeek 或 mock；显式指定 provider 时按显式值创建；未知 provider 立即抛出异常。</p>
 */
class GatewayConfigurationTest {

    /** 被测对象：真实的网关配置类，其 agentGateway 方法负责按配置创建适配器。 */
    private final GatewayConfiguration configuration = new GatewayConfiguration();
    /** 真实的 Jackson 对象映射器，仅作为工厂方法创建适配器所需的依赖传入。 */
    private final ObjectMapper objectMapper = new ObjectMapper();

    /**
     * 构造测试用 AI 配置：指定 provider 选择策略，并填入 DeepSeek、Qwen 的合法 base-url 与模型名，
     * 但故意不设置任何 API Key，由各测试按场景决定是否补充。
     *
     * @param provider app.ai.provider 的取值，如 auto、mock、qwen、unknown
     * @return 初始化好的配置对象
     */
    private AiProperties properties(String provider) {
        // 测试配置：provider 由参数决定，两个底座都只填地址和模型，暂不提供 API Key。
        AiProperties properties = new AiProperties();
        properties.setProvider(provider);
        properties.getDeepseek().setBaseUrl("https://api.deepseek.com");
        properties.getDeepseek().setModel("deepseek-flash");
        properties.getQwen().setBaseUrl("https://dashscope.aliyuncs.com/compatible-mode/v1");
        properties.getQwen().setModel("qwen-plus");
        return properties;
    }

    /**
     * auto 模式下 DeepSeek API Key 非空时，应创建 DeepSeekAgentAdapter，
     * 且对外暴露的 provider 为 deepseek、model 为配置的 deepseek-flash。
     */
    @Test
    void autoUsesDeepSeekWhenKeyIsPresent() {
        // auto 选择策略的配置，随后补上 DeepSeek Key。
        AiProperties properties = properties("auto");
        // 只有 DeepSeek Key 存在，auto 才会探测并选中 DeepSeek。
        properties.getDeepseek().setApiKey("test-key");
        // 工厂方法返回的网关实例，本场景应为 DeepSeekAgentAdapter。
        AgentGateway gateway = configuration.agentGateway(properties, objectMapper);
        assertInstanceOf(DeepSeekAgentAdapter.class, gateway);
        assertEquals("deepseek", gateway.provider());
        assertEquals("deepseek-flash", gateway.model());
    }

    /**
     * auto 模式下未配置任何 API Key 时，应回退到本地 MockAgentAdapter，
     * 对外暴露的 provider 为 mock，不需要真实上游服务。
     */
    @Test
    void autoFallsBackToMockWithoutKey() {
        // 注意：properties("auto") 没有设置 DeepSeek/Qwen 的 Key，触发无 Key 回退。
        AgentGateway gateway = configuration.agentGateway(properties("auto"), objectMapper);
        assertInstanceOf(MockAgentAdapter.class, gateway);
        assertEquals("mock", gateway.provider());
    }

    /**
     * 显式 provider 不受 auto 的 Key 探测影响：
     * 显式写 mock 时即使配置了 DeepSeek Key 仍返回 MockAgentAdapter；
     * 显式写 qwen 时创建 QwenAgentAdapter，provider 为 qwen、model 为配置的 qwen-plus。
     */
    @Test
    void explicitProviderOverridesAutoSelection() {
        // 第一份配置：显式 mock，同时故意放入 DeepSeek Key 以证明显式值优先于 auto 探测。
        AiProperties properties = properties("mock");
        properties.getDeepseek().setApiKey("test-key");
        // 显式 mock 应直接创建 MockAgentAdapter，而不是因为 Key 存在改选 DeepSeek。
        assertInstanceOf(MockAgentAdapter.class, configuration.agentGateway(properties, objectMapper));

        // 第二份配置：显式 qwen，并补齐 Qwen 的 API Key。
        AiProperties qwen = properties("qwen");
        qwen.getQwen().setApiKey("test-qwen-key");
        // 工厂方法返回的网关实例，本场景应为 QwenAgentAdapter。
        AgentGateway gateway = configuration.agentGateway(qwen, objectMapper);
        assertInstanceOf(QwenAgentAdapter.class, gateway);
        assertEquals("qwen", gateway.provider());
        assertEquals("qwen-plus", gateway.model());
    }

    /**
     * provider 取值不在 auto、mock、deepseek、qwen 范围内时，
     * 工厂方法应抛出 IllegalStateException 并拒绝该错误配置。
     */
    @Test
    void rejectsUnknownProvider() {
        // 传入未知 provider，期望工厂方法立即以异常报告配置错误。
        assertThrows(IllegalStateException.class,
                () -> configuration.agentGateway(properties("unknown"), objectMapper));
    }
}
