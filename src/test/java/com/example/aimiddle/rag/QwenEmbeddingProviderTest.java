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

/**
 * {@link QwenEmbeddingProvider} 的单元测试。
 *
 * <p>测试用 JDK 自带的 {@link HttpServer} 在 127.0.0.1 的随机端口启动本地桩服务，模拟
 * DashScope 兼容模式的 {@code POST /embeddings}；桩记录 Authorization 请求头和请求体，
 * 再按测试预设的状态码与响应体返回 JSON。测试范围：请求体与鉴权头、向量解析、provider 名称、
 * HTTP 错误统一映射为 EMBEDDING_ERROR、缺失 API Key 时构造失败。全程不访问真实 DashScope 服务。</p>
 */
class QwenEmbeddingProviderTest {

    /** 真实的 Jackson 对象映射器：既用于构造被测 provider，也用于解析桩捕获的请求体。 */
    private final ObjectMapper objectMapper = new ObjectMapper();
    /** 桩服务最近一次收到的 Authorization 请求头，由 handle 写入、测试线程读取。 */
    private final AtomicReference<String> lastAuth = new AtomicReference<>();
    /** 桩服务最近一次收到的请求体原始 JSON 字符串，由 handle 写入、测试线程读取。 */
    private final AtomicReference<String> lastBody = new AtomicReference<>();
    /** 桩服务下一次响应使用的 HTTP 状态码；volatile 保证测试线程的修改对桩线程可见。 */
    private volatile int responseStatus;
    /** 桩服务下一次响应使用的 JSON 响应体；volatile 保证测试线程的修改对桩线程可见。 */
    private volatile String responseBody;
    /** 本地 HTTP 桩服务，在 {@code @BeforeEach} 中创建并启动，在 {@code @AfterEach} 中停止。 */
    private HttpServer server;
    /** 注入 QwenEmbeddingProvider 的测试配置：Qwen base-url 指向本地桩，并带测试 Key、向量模型名与超时。 */
    private AiProperties properties;

    /**
     * 每个测试前启动本地桩服务并准备测试配置。
     *
     * <p>创建绑定 127.0.0.1 随机端口（端口 0 由系统分配）的 HttpServer，把
     * {@code /embeddings} 交给 {@link #handle} 处理并启动；随后构造 AiProperties：
     * 连接超时 2000ms、读取超时 5000ms，Qwen 的 base-url 指向桩地址、API Key 设为 test-qwen-key，
     * 同时填入 Qwen 对话模型占位 qwen-plus；embedding.provider 设为 qwen，
     * embedding.qwenModel 设为向量模型 text-embedding-v4（实际请求使用后者）。
     * 此方法不预设桩响应，由各测试自行填写 responseStatus 与 responseBody。</p>
     *
     * @throws IOException 创建或启动本地 HttpServer 失败时抛出
     */
    @BeforeEach
    void setUp() throws IOException {
        // 端口传 0 表示由系统分配一个当前空闲的随机端口，避免与其他测试或进程冲突。
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/embeddings", this::handle);
        server.start();

        // 测试配置：超时固定，Qwen 的 base-url 指向刚启动的本地桩。
        properties = new AiProperties();
        properties.setConnectTimeoutMs(2000);
        properties.setReadTimeoutMs(5000);
        properties.getQwen().setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort());
        properties.getQwen().setApiKey("test-qwen-key");
        properties.getQwen().setModel("qwen-plus");
        properties.getEmbedding().setProvider("qwen");
        properties.getEmbedding().setQwenModel("text-embedding-v4");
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
     * 正常 200 响应场景：验证 {@link QwenEmbeddingProvider} 向 {@code /embeddings} 发送
     * 配置的向量模型名与输入文本、携带 Qwen API Key 的 Bearer 鉴权头，
     * 并把响应 data[0].embedding 解析为 float 向量；provider 名称为 qwen-embedding。
     */
    @Test
    void callsEmbeddingsEndpointAndParsesVector() throws Exception {
        // 桩返回 200 成功，响应体中 data[0].embedding 为三个浮点数。
        responseStatus = 200;
        responseBody = "{\"data\":[{\"embedding\":[0.1,0.2,0.3]}],\"model\":\"text-embedding-v4\"}";

        // 真实的 QwenEmbeddingProvider，其 RestClient 指向本地桩服务。
        QwenEmbeddingProvider provider = new QwenEmbeddingProvider(properties, objectMapper);
        // vector 是 embed 解析出的向量，预期与响应中的 [0.1, 0.2, 0.3] 一致（误差 0.0001）。
        float[] vector = provider.embed("hello");

        assertEquals("qwen-embedding", provider.name());
        assertArrayEquals(new float[]{0.1f, 0.2f, 0.3f}, vector, 0.0001f);
        // 请求侧：鉴权头为 “Bearer + 配置的 Key”。
        assertEquals("Bearer test-qwen-key", lastAuth.get());
        // sent 是桩捕获到的请求体：模型应取 embedding.qwenModel，input 为待向量化文本。
        JsonNode sent = objectMapper.readTree(lastBody.get());
        assertEquals("text-embedding-v4", sent.get("model").asText());
        assertEquals("hello", sent.get("input").asText());
    }

    /**
     * 向量服务返回 HTTP 401（Key 无效）时，embed 应抛出 AiUpstreamException，
     * 错误码统一映射为 EMBEDDING_ERROR（而非对话适配器的鉴权错误码），
     * 且 detail 保留状态码 401 以便排查。
     */
    @Test
    void mapsEmbeddingHttpError() {
        // 模拟 Key 无效时的 401 响应及上游错误体。
        responseStatus = 401;
        responseBody = "{\"error\":{\"message\":\"invalid key\"}}";
        // 真实的 QwenEmbeddingProvider，base-url 指向本地桩。
        QwenEmbeddingProvider provider = new QwenEmbeddingProvider(properties, objectMapper);

        // ex 是捕获到的上游异常：向量化的 HTTP 错误统一归为 EMBEDDING_ERROR。
        AiUpstreamException ex = assertThrows(AiUpstreamException.class, () -> provider.embed("hello"));
        assertEquals(ErrorCode.EMBEDDING_ERROR, ex.getErrorCode());
        assertTrue(ex.getDetail().contains("401"));
    }

    /**
     * Qwen API Key 为空白时，构造 QwenEmbeddingProvider 应抛出 IllegalStateException，
     * 并通过消息提示必须配置 DASHSCOPE_API_KEY，避免带空 Key 启动。
     */
    @Test
    void rejectsMissingKeyWhenConstructed() {
        // 清空 Qwen 测试 Key，模拟未设置 DASHSCOPE_API_KEY。
        properties.getQwen().setApiKey("");
        // ex 是构造阶段抛出的异常，消息中应提示对应的环境变量名。
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> new QwenEmbeddingProvider(properties, objectMapper));
        assertTrue(ex.getMessage().contains("DASHSCOPE_API_KEY"));
    }

    /**
     * 本地桩服务的请求处理器：记录本次请求的 Authorization 头与 UTF-8 请求体，
     * 然后按测试线程当前设置的 responseStatus 与 responseBody 写回 JSON 响应并关闭交换。
     *
     * @param exchange JDK HttpServer 传入的本次 HTTP 交换对象，用于读取请求并写回响应
     * @throws IOException 读取请求体、写回响应或关闭交换失败时抛出
     */
    private void handle(HttpExchange exchange) throws IOException {
        // 记录鉴权头，供测试断言是否携带 Bearer Token。
        lastAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));
        // 读取完整请求体并按 UTF-8 解码，供测试检查发送的 model 与 input。
        lastBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
        // bytes 是预设响应体的 UTF-8 字节，既用于声明 Content-Length 也用于写出响应。
        byte[] bytes = responseBody.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(responseStatus, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}
