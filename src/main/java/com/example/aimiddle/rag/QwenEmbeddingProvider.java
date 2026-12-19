package com.example.aimiddle.rag;

import com.example.aimiddle.common.ErrorCode;
import com.example.aimiddle.config.AiProperties;
import com.example.aimiddle.gateway.AiUpstreamException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.util.StringUtils;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.io.IOException;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 可选的 Qwen（DashScope OpenAI 兼容模式）Embedding 适配器。
 * 仅当 {@code app.ai.embedding.provider=qwen} 时由 {@link EmbeddingConfiguration} 创建；
 * 默认的 {@code local} 使用本地向量化，不会创建本适配器。
 * 构造时要求 Qwen 的 baseUrl、apiKey 和 Embedding 模型名均有有效文本，否则抛出异常。
 * {@link #embed(String)} 向 {@code /embeddings} 发送 HTTP 请求，读取 {@code data[0].embedding}，
 * 并把上游失败统一转换为业务错误码 EMBEDDING_ERROR（50002）。
 */
public class QwenEmbeddingProvider implements EmbeddingProvider {

    /** 远程向量模型名称，来自配置并去除首尾空白，随每次请求发送。 */
    private final String model;
    /** 已配置基础地址、Bearer 鉴权和连接/读取超时的 RestClient，用于调用远程向量接口。 */
    private final RestClient restClient;
    /** Jackson 对象映射器，用于把向量接口的原始响应体解析为 JSON 树。 */
    private final ObjectMapper objectMapper;

    /**
     * 校验 Qwen 向量服务配置，并构建带鉴权和超时的 HTTP 客户端。
     *
     * @param properties AI 配置，读取 Qwen 的 baseUrl、apiKey、模型名及超时毫秒数
     * @param objectMapper 用于解析远程响应的 Jackson 对象映射器
     * @throws IllegalStateException Qwen 配置缺失、baseUrl 或 apiKey 为空白，或 Embedding 模型名为空
     */
    public QwenEmbeddingProvider(AiProperties properties, ObjectMapper objectMapper) {
        AiProperties.Provider qwen = properties.getQwen(); // Qwen 服务连接配置，包括地址、密钥和对话模型
        if (qwen == null || !StringUtils.hasText(qwen.getBaseUrl()) || !StringUtils.hasText(qwen.getApiKey())) {
            throw new IllegalStateException("EMBEDDING_PROVIDER=qwen 时必须配置 DASHSCOPE_API_KEY（Qwen 向量服务）");
        }
        if (!StringUtils.hasText(properties.getEmbedding().getQwenModel())) {
            throw new IllegalStateException("Qwen embedding 模型名为空");
        }
        this.model = properties.getEmbedding().getQwenModel().trim(); // 保存清理后的远程 Embedding 模型名
        this.objectMapper = objectMapper;

        String baseUrl = qwen.getBaseUrl().trim(); // 基础地址，后面统一去掉末尾斜杠，避免与接口路径拼接出双斜杠
        while (baseUrl.endsWith("/")) {
            baseUrl = baseUrl.substring(0, baseUrl.length() - 1);
        }
        HttpClient httpClient = HttpClient.newBuilder() // JDK HTTP 客户端，配置建立连接的超时时间
                .connectTimeout(Duration.ofMillis(properties.getConnectTimeoutMs()))
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient); // 为 RestClient 适配 JDK 客户端并设置读取超时
        requestFactory.setReadTimeout(Duration.ofMillis(properties.getReadTimeoutMs()));
        this.restClient = RestClient.builder() // 固定基础地址和鉴权头，后续每次向量化复用同一个客户端
                .baseUrl(baseUrl)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + qwen.getApiKey().trim())
                .requestFactory(requestFactory)
                .build();
    }

    /**
     * 返回 Qwen 适配器的名称，用于区分当前使用的向量化提供方。
     *
     * @return 固定名称 {@code qwen-embedding}
     */
    @Override
    public String name() {
        return "qwen-embedding";
    }

    /**
     * 调用 Qwen 的 OpenAI 兼容向量接口，把文本转换为远程模型返回的向量。
     * 请求使用 JSON，指定模型、输入文本和 {@code encoding_format=float}；
     * 上游 HTTP 错误、连接失败、响应无法解析或返回空向量时，都转换为 EMBEDDING_ERROR。
     *
     * @param text 待向量化的文本；null 会按空字符串发送，具体返回由上游决定
     * @return 按响应顺序解析出的浮点向量，长度由远程模型决定
     * @throws AiUpstreamException 向量服务返回错误、不可访问、响应解析失败或没有返回有效向量
     */
    @Override
    public float[] embed(String text) {
        Map<String, Object> payload = new LinkedHashMap<>(); // 按固定字段顺序组织请求体，LinkedHashMap 保留插入顺序
        payload.put("model", model); // 指定用于向量化的远程模型
        payload.put("input", text == null ? "" : text); // 文本输入；null 以空字符串发送
        payload.put("encoding_format", "float"); // 要求返回普通浮点数组，便于逐项解析
        try {
            String raw = restClient.post() // 发送 POST /embeddings，先拿到原始响应字符串
                    .uri("/embeddings")
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(payload)
                    .retrieve()
                    .body(String.class);
            JsonNode root = objectMapper.readTree(raw == null ? "" : raw); // 响应 JSON 的根节点
            JsonNode embeddingNode = root.path("data").path(0).path("embedding"); // 兼容 OpenAI 协议：取第一条数据的 embedding 数组
            if (!embeddingNode.isArray() || embeddingNode.isEmpty()) {
                throw new AiUpstreamException(ErrorCode.EMBEDDING_ERROR,
                        "文本向量化失败，请稍后重试", "qwen embedding returned an empty vector");
            }
            float[] vector = new float[embeddingNode.size()]; // 远程返回的每个数值对应一个向量分量
            for (int i = 0; i < vector.length; i++) {
                vector[i] = (float) embeddingNode.get(i).asDouble(); // Jackson 数值节点先取 double，再转换为 float 存储
            }
            return vector;
        } catch (AiUpstreamException ex) {
            throw ex; // 空向量等已转换好的业务异常直接向上抛出
        } catch (RestClientResponseException ex) {
            // 上游返回非成功 HTTP 状态：保留状态码和截断后的响应体，便于排查配置或服务问题。
            throw new AiUpstreamException(ErrorCode.EMBEDDING_ERROR, "文本向量化失败，请检查向量服务配置",
                    "qwen embedding HTTP " + ex.getStatusCode().value() + ": " + brief(ex.getResponseBodyAsString()));
        } catch (ResourceAccessException ex) {
            // 连接超时、读取超时或网络不可达等 I/O 访问异常。
            throw new AiUpstreamException(ErrorCode.EMBEDDING_ERROR, "文本向量化失败：无法连接向量服务",
                    "qwen embedding access error: " + brief(ex.getMessage()));
        } catch (RestClientException ex) {
            // 除 HTTP 状态错误和资源访问失败之外的其他客户端调用异常。
            throw new AiUpstreamException(ErrorCode.EMBEDDING_ERROR, "文本向量化失败，请稍后重试",
                    "qwen embedding client error: " + brief(ex.getMessage()));
        } catch (IOException ex) {
            // 读取响应体或把响应 JSON 解析为树时发生的 I/O 异常。
            throw new AiUpstreamException(ErrorCode.EMBEDDING_ERROR, "文本向量化失败，请稍后重试",
                    "qwen embedding response parse error: " + brief(ex.getMessage()));
        }
    }

    /**
     * 压缩异常详情中的空白字符并限制长度，避免上游返回的大段内容直接进入错误详情。
     *
     * @param value 原始异常消息或响应体，允许为 null
     * @return 空白折叠成单个空格并去掉首尾空白后的文本；超过 300 个字符时截断并追加省略号，
     *         null 返回空字符串
     */
    private String brief(String value) {
        if (value == null) {
            return "";
        }
        String collapsed = value.replaceAll("\\s+", " ").trim(); // 把连续空白压缩为空格，便于单行记录错误详情
        return collapsed.length() <= 300 ? collapsed : collapsed.substring(0, 300) + "...";
    }
}
