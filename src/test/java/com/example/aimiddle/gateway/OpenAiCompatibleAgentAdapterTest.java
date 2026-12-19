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

class OpenAiCompatibleAgentAdapterTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final AtomicReference<String> lastAuth = new AtomicReference<>();
    private final AtomicReference<String> lastBody = new AtomicReference<>();

    private HttpServer server;
    private AiProperties properties;
    private volatile int responseStatus;
    private volatile String responseBody;

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/chat/completions", this::handle);
        server.start();

        properties = new AiProperties();
        properties.setConnectTimeoutMs(2000);
        properties.setReadTimeoutMs(5000);
        properties.setDefaultTemperature(0.7);
        properties.setDefaultMaxTokens(1024);
        properties.getDeepseek().setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort());
        properties.getDeepseek().setApiKey("test-key");
        properties.getDeepseek().setModel("deepseek-flash");
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void sendsOpenAiCompatibleRequestAndParsesReply() throws Exception {
        responseStatus = 200;
        responseBody = """
                {"id":"chatcmpl-test","model":"deepseek-flash","choices":[{"index":0,
                "message":{"role":"assistant","content":"你好，我是测试回答"},"finish_reason":"stop"}],
                "usage":{"prompt_tokens":12,"completion_tokens":7,"total_tokens":19}}
                """;

        DeepSeekAgentAdapter adapter = new DeepSeekAgentAdapter(properties, objectMapper);
        AgentReply reply = adapter.chat(new AgentRequest(List.of(
                new ChatMessage("system", "你是助手"),
                new ChatMessage("user", "你好")), 0.3, 64));

        assertEquals("deepseek", reply.provider());
        assertEquals("deepseek-flash", reply.model());
        assertEquals("你好，我是测试回答", reply.content());
        assertEquals("stop", reply.finishReason());
        assertEquals(12, reply.usage().promptTokens());
        assertEquals(7, reply.usage().completionTokens());
        assertEquals(19, reply.usage().totalTokens());
        assertTrue(reply.latencyMs() >= 0);

        assertEquals("Bearer test-key", lastAuth.get());
        JsonNode sent = objectMapper.readTree(lastBody.get());
        assertEquals("deepseek-flash", sent.get("model").asText());
        assertFalse(sent.get("stream").asBoolean());
        assertEquals(0.3, sent.get("temperature").asDouble(), 0.0001);
        assertEquals(64, sent.get("max_tokens").asInt());
        assertEquals(2, sent.get("messages").size());
        assertEquals("user", sent.get("messages").get(1).get("role").asText());
        assertEquals("你好", sent.get("messages").get(1).get("content").asText());
    }

    @Test
    void usesDefaultGenerationParametersWhenNotProvided() throws Exception {
        responseStatus = 200;
        responseBody = """
                {"model":"deepseek-flash","choices":[{"message":{"role":"assistant","content":"ok"},"finish_reason":"stop"}],
                "usage":{"prompt_tokens":1,"completion_tokens":1,"total_tokens":2}}
                """;

        new DeepSeekAgentAdapter(properties, objectMapper)
                .chat(new AgentRequest(List.of(new ChatMessage("user", "hi")), null, null));

        JsonNode sent = objectMapper.readTree(lastBody.get());
        assertEquals(0.7, sent.get("temperature").asDouble(), 0.0001);
        assertEquals(1024, sent.get("max_tokens").asInt());
    }

    @Test
    void mapsUnauthorizedResponseToAuthError() {
        responseStatus = 401;
        responseBody = "{\"error\":{\"message\":\"invalid api key\"}}";

        AiUpstreamException ex = assertThrows(AiUpstreamException.class,
                () -> new DeepSeekAgentAdapter(properties, objectMapper)
                        .chat(new AgentRequest(List.of(new ChatMessage("user", "hi")), null, null)));

        assertEquals(ErrorCode.AI_UPSTREAM_AUTH_ERROR, ex.getErrorCode());
        assertTrue(ex.getMessage().contains("鉴权"));
        assertTrue(ex.getDetail().contains("401"));
        assertTrue(ex.getDetail().contains("invalid api key"));
    }

    @Test
    void mapsRateLimitAndServerErrors() {
        responseStatus = 429;
        responseBody = "{\"error\":{\"message\":\"rate limit reached\"}}";
        AiUpstreamException rateLimited = assertThrows(AiUpstreamException.class,
                () -> new DeepSeekAgentAdapter(properties, objectMapper)
                        .chat(new AgentRequest(List.of(new ChatMessage("user", "hi")), null, null)));
        assertEquals(ErrorCode.AI_UPSTREAM_RATE_LIMITED, rateLimited.getErrorCode());

        responseStatus = 500;
        responseBody = "{\"error\":{\"message\":\"server overloaded\"}}";
        AiUpstreamException serverError = assertThrows(AiUpstreamException.class,
                () -> new DeepSeekAgentAdapter(properties, objectMapper)
                        .chat(new AgentRequest(List.of(new ChatMessage("user", "hi")), null, null)));
        assertEquals(ErrorCode.AI_UPSTREAM_ERROR, serverError.getErrorCode());
        assertTrue(serverError.getDetail().contains("500"));
    }

    @Test
    void rejectsMissingApiKeyAtConstruction() {
        properties.getDeepseek().setApiKey("");
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> new DeepSeekAgentAdapter(properties, objectMapper));
        assertTrue(ex.getMessage().contains("API Key"));
    }

    @Test
    void mapsEmptyContentFromMaxTokensTruncationToHelpfulError() {
        responseStatus = 200;
        responseBody = """
                {"model":"deepseek-flash","choices":[{"index":0,
                "message":{"role":"assistant","content":"","reasoning_content":"still thinking"},
                "finish_reason":"length"}],"usage":{"prompt_tokens":10,"completion_tokens":32,"total_tokens":42}}
                """;

        AiUpstreamException ex = assertThrows(AiUpstreamException.class,
                () -> new DeepSeekAgentAdapter(properties, objectMapper)
                        .chat(new AgentRequest(List.of(new ChatMessage("user", "hi")), null, 32)));

        assertEquals(ErrorCode.AI_UPSTREAM_ERROR, ex.getErrorCode());
        assertTrue(ex.getMessage().contains("max_tokens"));
        assertTrue(ex.getDetail().contains("finish_reason=length"));
    }

    private void handle(HttpExchange exchange) throws IOException {
        lastAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));
        lastBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
        byte[] bytes = responseBody.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(responseStatus, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}
