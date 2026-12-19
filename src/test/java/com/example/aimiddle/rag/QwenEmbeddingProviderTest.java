package com.example.aimiddle.rag;

import com.example.aimiddle.common.ErrorCode;
import com.example.aimiddle.config.AiProperties;
import com.example.aimiddle.gateway.AiUpstreamException;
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
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QwenEmbeddingProviderTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final AtomicReference<String> lastAuth = new AtomicReference<>();
    private final AtomicReference<String> lastBody = new AtomicReference<>();
    private volatile int responseStatus;
    private volatile String responseBody;
    private HttpServer server;
    private AiProperties properties;

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/embeddings", this::handle);
        server.start();

        properties = new AiProperties();
        properties.setConnectTimeoutMs(2000);
        properties.setReadTimeoutMs(5000);
        properties.getQwen().setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort());
        properties.getQwen().setApiKey("test-qwen-key");
        properties.getQwen().setModel("qwen-plus");
        properties.getEmbedding().setProvider("qwen");
        properties.getEmbedding().setQwenModel("text-embedding-v4");
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void callsEmbeddingsEndpointAndParsesVector() throws Exception {
        responseStatus = 200;
        responseBody = "{\"data\":[{\"embedding\":[0.1,0.2,0.3]}],\"model\":\"text-embedding-v4\"}";

        QwenEmbeddingProvider provider = new QwenEmbeddingProvider(properties, objectMapper);
        float[] vector = provider.embed("hello");

        assertEquals("qwen-embedding", provider.name());
        assertArrayEquals(new float[]{0.1f, 0.2f, 0.3f}, vector, 0.0001f);
        assertEquals("Bearer test-qwen-key", lastAuth.get());
        JsonNode sent = objectMapper.readTree(lastBody.get());
        assertEquals("text-embedding-v4", sent.get("model").asText());
        assertEquals("hello", sent.get("input").asText());
    }

    @Test
    void mapsEmbeddingHttpError() {
        responseStatus = 401;
        responseBody = "{\"error\":{\"message\":\"invalid key\"}}";
        QwenEmbeddingProvider provider = new QwenEmbeddingProvider(properties, objectMapper);

        AiUpstreamException ex = assertThrows(AiUpstreamException.class, () -> provider.embed("hello"));
        assertEquals(ErrorCode.EMBEDDING_ERROR, ex.getErrorCode());
        assertTrue(ex.getDetail().contains("401"));
    }

    @Test
    void rejectsMissingKeyWhenConstructed() {
        properties.getQwen().setApiKey("");
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> new QwenEmbeddingProvider(properties, objectMapper));
        assertTrue(ex.getMessage().contains("DASHSCOPE_API_KEY"));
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
