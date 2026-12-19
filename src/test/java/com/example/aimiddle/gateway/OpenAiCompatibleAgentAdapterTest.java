package com.example.aimiddle.gateway;

import com.example.aimiddle.common.ErrorCode;
import com.example.aimiddle.config.AiProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link OpenAiCompatibleAgentAdapter} 的单元测试，通过子类 {@link DeepSeekAgentAdapter} 驱动。
 *
 * <p>测试用 JDK 自带的 {@link HttpServer} 在 127.0.0.1 的随机端口启动本地桩服务，模拟
 * {@code POST /chat/completions}；桩把收到的 Authorization 请求头和请求体记录到
 * {@link AtomicReference}，再按各测试预先设置的响应状态码与响应体返回 JSON。
 * 测试范围：请求体序列化与响应解析、未指定生成参数时回退默认值、
 * 401/429/500 的错误码映射、缺失 API Key 时构造失败，以及 max_tokens 截断导致空内容时的提示。
 * 全程不访问真实 AI 服务。</p>
 */
class OpenAiCompatibleAgentAdapterTest {

    /** 真实的 Jackson 对象映射器：既用于构造适配器，也用于反序列化桩捕获的请求体做断言。 */
    private final ObjectMapper objectMapper = new ObjectMapper();
    /** 桩服务最近一次收到的 Authorization 请求头，由 handle 写入、测试线程读取。 */
    private final AtomicReference<String> lastAuth = new AtomicReference<>();
    /** 桩服务最近一次收到的请求体原始 JSON 字符串，由 handle 写入、测试线程读取。 */
    private final AtomicReference<String> lastBody = new AtomicReference<>();

    /** 本地 HTTP 桩服务，在 {@code @BeforeEach} 中创建并启动，在 {@code @AfterEach} 中停止。 */
    private HttpServer server;
    /** 注入适配器的测试配置：DeepSeek 的 base-url 指向本地桩，并带测试 Key、模型、超时和默认生成参数。 */
    private AiProperties properties;
    /** 桩服务下一次响应使用的 HTTP 状态码；volatile 保证测试线程的修改对桩线程可见。 */
    private volatile int responseStatus;
    /** 桩服务下一次响应使用的 JSON 响应体；volatile 保证测试线程的修改对桩线程可见。 */
    private volatile String responseBody;

    /**
     * 每个测试前启动本地桩服务并准备测试配置。
     *
     * <p>创建绑定 127.0.0.1 随机端口（端口 0 由系统分配）的 HttpServer，把
     * {@code /chat/completions} 交给 {@link #handle} 处理并启动；随后构造 AiProperties：
     * 连接超时 2000ms、读取超时 5000ms、默认 temperature=0.7、默认 max_tokens=1024，
     * 并把 DeepSeek 的 base-url 指向桩地址、API Key 设为 test-key、模型设为 deepseek-flash。
     * 此方法不预设桩响应，由各测试自行填写 responseStatus 与 responseBody。</p>
     *
     * @throws IOException 创建或启动本地 HttpServer 失败时抛出
     */
    @BeforeEach
    void setUp() throws IOException {
        // 端口传 0 表示由系统分配一个当前空闲的随机端口，避免与其他测试或进程冲突。
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/chat/completions", this::handle);
        server.start();

        // 测试配置：超时与默认生成参数固定，DeepSeek 的 base-url 指向刚启动的本地桩。
        properties = new AiProperties();
        properties.setConnectTimeoutMs(2000);
        properties.setReadTimeoutMs(5000);
        properties.setDefaultTemperature(0.7);
        properties.setDefaultMaxTokens(1024);
        properties.getDeepseek().setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort());
        properties.getDeepseek().setApiKey("test-key");
        properties.getDeepseek().setModel("deepseek-flash");
    }

    /**
     * 每个测试后停止本地桩服务并立即释放端口（延迟为 0），避免测试之间互相影响。
     * 若 setUp 在启动服务前就失败，server 可能仍为 null，因此先判空。
     */
    @AfterEach
    void tearDown() {
        // 防御性判空：只有桩服务已创建时才需要停止。
        if (server != null) {
            server.stop(0);
        }
    }

    /**
     * 正常 200 响应场景：验证适配器按 OpenAI Chat Completions 兼容协议发送请求
     * （Bearer 鉴权、模型名、非流式、显式 temperature 与 max_tokens、完整消息列表），
     * 并把响应中的回答内容、模型、finish_reason、token 用量解析为 AgentReply，耗时非负。
     */
    @Test
    void sendsOpenAiCompatibleRequestAndParsesReply() throws Exception {
        // 桩返回 200 成功，响应体是一条带 usage 的助手回复。
        responseStatus = 200;
        // 桩响应体：回答内容为“你好，我是测试回答”，finish_reason=stop，token 用量为 12/7/19。
        responseBody = """
                {"id":"chatcmpl-test","model":"deepseek-flash","choices":[{"index":0,
                "message":{"role":"assistant","content":"你好，我是测试回答"},"finish_reason":"stop"}],
                "usage":{"prompt_tokens":12,"completion_tokens":7,"total_tokens":19}}
                """;

        // 用 DeepSeek 子类发起真实 HTTP 调用，但请求目标是本机桩服务。
        DeepSeekAgentAdapter adapter = new DeepSeekAgentAdapter(properties, objectMapper);
        // 调用方传入 system+user 两条消息，并显式指定 temperature=0.3、maxTokens=64。
        AgentReply reply = adapter.chat(new AgentRequest(List.of(
                new ChatMessage("system", "你是助手"),
                new ChatMessage("user", "你好")), 0.3, 64));

        // 响应解析：provider 与 model 被回填，正文、结束原因、token 用量与耗时均正确。
        assertEquals("deepseek", reply.provider());
        assertEquals("deepseek-flash", reply.model());
        assertEquals("你好，我是测试回答", reply.content());
        assertEquals("stop", reply.finishReason());
        assertEquals(12, reply.usage().promptTokens());
        assertEquals(7, reply.usage().completionTokens());
        assertEquals(19, reply.usage().totalTokens());
        assertTrue(reply.latencyMs() >= 0);

        // 请求序列化：鉴权头为 “Bearer + 配置的 Key”，并检查桩捕获到的 JSON 请求体。
        assertEquals("Bearer test-key", lastAuth.get());
        // sent 是桩捕获到的 OpenAI 兼容请求体，下面逐项断言其中的字段。
        JsonNode sent = objectMapper.readTree(lastBody.get());
        assertEquals("deepseek-flash", sent.get("model").asText());
        assertFalse(sent.get("stream").asBoolean());
        assertEquals(0.3, sent.get("temperature").asDouble(), 0.0001);
        assertEquals(64, sent.get("max_tokens").asInt());
        assertEquals(2, sent.get("messages").size());
        assertEquals("user", sent.get("messages").get(1).get("role").asText());
        assertEquals("你好", sent.get("messages").get(1).get("content").asText());
    }

    /**
     * 请求中 temperature 与 maxTokens 均为 null 时，应回退到 AiProperties 中配置的
     * 默认值：temperature=0.7、max_tokens=1024，并随请求发送给上游。
     */
    @Test
    void usesDefaultGenerationParametersWhenNotProvided() throws Exception {
        // 桩返回 200 成功，响应体给出一条最小可用的助手回复。
        responseStatus = 200;
        responseBody = """
                {"model":"deepseek-flash","choices":[{"message":{"role":"assistant","content":"ok"},"finish_reason":"stop"}],
                "usage":{"prompt_tokens":1,"completion_tokens":1,"total_tokens":2}}
                """;

        // 请求的 temperature 与 maxTokens 都传 null，触发默认生成参数回退。
        new DeepSeekAgentAdapter(properties, objectMapper)
                .chat(new AgentRequest(List.of(new ChatMessage("user", "hi")), null, null));

        // sent 是桩捕获到的请求体：断言默认生成参数已由适配器补入。
        JsonNode sent = objectMapper.readTree(lastBody.get());
        assertEquals(0.7, sent.get("temperature").asDouble(), 0.0001);
        assertEquals(1024, sent.get("max_tokens").asInt());
    }

    /**
     * 上游返回 HTTP 401（API Key 无效）时，应抛出 AiUpstreamException，
     * 错误码映射为 AI_UPSTREAM_AUTH_ERROR；面向用户的 message 含“鉴权”，
     * detail 保留状态码 401 与上游返回的 invalid api key，便于定位问题。
     */
    @Test
    void mapsUnauthorizedResponseToAuthError() {
        // 模拟无效 API Key 导致的 401 未授权响应。
        responseStatus = 401;
        // 上游错误体：error.message 会被适配器提取到异常 detail 中。
        responseBody = "{\"error\":{\"message\":\"invalid api key\"}}";

        // ex 是断言捕获到的上游异常，下面检查其错误码、用户提示与排查详情。
        AiUpstreamException ex = assertThrows(AiUpstreamException.class,
                () -> new DeepSeekAgentAdapter(properties, objectMapper)
                        .chat(new AgentRequest(List.of(new ChatMessage("user", "hi")), null, null)));

        assertEquals(ErrorCode.AI_UPSTREAM_AUTH_ERROR, ex.getErrorCode());
        assertTrue(ex.getMessage().contains("鉴权"));
        assertTrue(ex.getDetail().contains("401"));
        assertTrue(ex.getDetail().contains("invalid api key"));
    }

    /**
     * 在同一个测试内依次切换桩响应，验证另外两种 HTTP 错误映射：
     * 429 限流对应 AI_UPSTREAM_RATE_LIMITED；500 服务端错误对应 AI_UPSTREAM_ERROR，
     * 且 detail 保留状态码 500。
     */
    @Test
    void mapsRateLimitAndServerErrors() {
        // 先把桩设置为 429 限流响应，并给出上游错误说明。
        responseStatus = 429;
        responseBody = "{\"error\":{\"message\":\"rate limit reached\"}}";
        // rateLimited 是限流场景捕获的异常，错误码应为 AI_UPSTREAM_RATE_LIMITED。
        AiUpstreamException rateLimited = assertThrows(AiUpstreamException.class,
                () -> new DeepSeekAgentAdapter(properties, objectMapper)
                        .chat(new AgentRequest(List.of(new ChatMessage("user", "hi")), null, null)));
        assertEquals(ErrorCode.AI_UPSTREAM_RATE_LIMITED, rateLimited.getErrorCode());

        // 再把桩切换为 500 服务端错误；每次调用都会新建适配器并发起一次请求。
        responseStatus = 500;
        responseBody = "{\"error\":{\"message\":\"server overloaded\"}}";
        // serverError 是服务端错误场景捕获的异常：归为通用上游错误，detail 记录 500。
        AiUpstreamException serverError = assertThrows(AiUpstreamException.class,
                () -> new DeepSeekAgentAdapter(properties, objectMapper)
                        .chat(new AgentRequest(List.of(new ChatMessage("user", "hi")), null, null)));
        assertEquals(ErrorCode.AI_UPSTREAM_ERROR, serverError.getErrorCode());
        assertTrue(serverError.getDetail().contains("500"));
    }

    /**
     * 构造适配器时若 DeepSeek API Key 为空白，应立即抛出 IllegalStateException，
     * 在装配阶段就暴露配置缺失，而不是等到真正发起请求时才失败；异常消息提示缺少 API Key。
     */
    @Test
    void rejectsMissingApiKeyAtConstruction() {
        // 把测试 Key 置为空串，模拟未配置 DEEPSEEK_API_KEY。
        properties.getDeepseek().setApiKey("");
        // ex 是构造阶段抛出的异常，消息中应明确指出 API Key 缺失。
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> new DeepSeekAgentAdapter(properties, objectMapper));
        assertTrue(ex.getMessage().contains("API Key"));
    }

    /**
     * 响应 HTTP 状态为 200，但 choices[0].message.content 为空且 finish_reason=length
     * （输出被 max_tokens 截断）时，适配器应抛出 AI_UPSTREAM_ERROR，而不是返回空回答；
     * 消息提示增大 max_tokens，detail 记录 finish_reason=length。
     * 即使上游还返回了 reasoning_content，只要最终 content 为空就按该提示处理。
     */
    @Test
    void mapsEmptyContentFromMaxTokensTruncationToHelpfulError() {
        // 即使 HTTP 是 200，空内容仍会被适配器视为上游错误。
        responseStatus = 200;
        // 桩响应体：content 为空、仅带 reasoning_content，finish_reason 明确为 length。
        responseBody = """
                {"model":"deepseek-flash","choices":[{"index":0,
                "message":{"role":"assistant","content":"","reasoning_content":"still thinking"},
                "finish_reason":"length"}],"usage":{"prompt_tokens":10,"completion_tokens":32,"total_tokens":42}}
                """;

        // ex 是捕获到的上游异常；请求只给 32 个 max_tokens，模拟思考耗尽额度却未产出最终回答。
        AiUpstreamException ex = assertThrows(AiUpstreamException.class,
                () -> new DeepSeekAgentAdapter(properties, objectMapper)
                        .chat(new AgentRequest(List.of(new ChatMessage("user", "hi")), null, 32)));

        // 错误码为通用上游错误，message 给出 max_tokens 调大提示，detail 保留 finish_reason=length。
        assertEquals(ErrorCode.AI_UPSTREAM_ERROR, ex.getErrorCode());
        assertTrue(ex.getMessage().contains("max_tokens"));
        assertTrue(ex.getDetail().contains("finish_reason=length"));
    }

    /**
     * 本地桩服务的请求处理器：记录本次请求的 Authorization 头与 UTF-8 请求体，
     * 然后按测试线程当前设置的 responseStatus 与 responseBody 写回 JSON 响应并关闭交换。
     *
     * @param exchange JDK HttpServer 传入的本次 HTTP 交换对象，用于读取请求并写回响应
     * @throws IOException 读取请求体、写回响应或关闭交换失败时抛出
     */
    private void handle(HttpExchange exchange) throws IOException {
        // 记录鉴权头，供测试断言适配器是否正确发送了 Bearer Token。
        lastAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));
        // 读取完整请求体并按 UTF-8 解码，供测试反序列化后检查发送的 JSON 字段。
        lastBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
        // bytes 是预设响应体的 UTF-8 字节，既用于声明 Content-Length 也用于写出响应。
        byte[] bytes = responseBody.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(responseStatus, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}
