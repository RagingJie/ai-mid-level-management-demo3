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
 * 未配置 DASHSCOPE_API_KEY 时不会被创建；默认使用本地向量化，无需此适配器。
 */
public class QwenEmbeddingProvider implements EmbeddingProvider {

    private final String model;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    public QwenEmbeddingProvider(AiProperties properties, ObjectMapper objectMapper) {
        AiProperties.Provider qwen = properties.getQwen();
        if (qwen == null || !StringUtils.hasText(qwen.getBaseUrl()) || !StringUtils.hasText(qwen.getApiKey())) {
            throw new IllegalStateException("EMBEDDING_PROVIDER=qwen 时必须配置 DASHSCOPE_API_KEY（Qwen 向量服务）");
        }
        if (!StringUtils.hasText(properties.getEmbedding().getQwenModel())) {
            throw new IllegalStateException("Qwen embedding 模型名为空");
        }
        this.model = properties.getEmbedding().getQwenModel().trim();
        this.objectMapper = objectMapper;

        String baseUrl = qwen.getBaseUrl().trim();
        while (baseUrl.endsWith("/")) {
            baseUrl = baseUrl.substring(0, baseUrl.length() - 1);
        }
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(properties.getConnectTimeoutMs()))
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(Duration.ofMillis(properties.getReadTimeoutMs()));
        this.restClient = RestClient.builder()
                .baseUrl(baseUrl)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + qwen.getApiKey().trim())
                .requestFactory(requestFactory)
                .build();
    }

    @Override
    public String name() {
        return "qwen-embedding";
    }

    @Override
    public float[] embed(String text) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("model", model);
        payload.put("input", text == null ? "" : text);
        payload.put("encoding_format", "float");
        try {
            String raw = restClient.post()
                    .uri("/embeddings")
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(payload)
                    .retrieve()
                    .body(String.class);
            JsonNode root = objectMapper.readTree(raw == null ? "" : raw);
            JsonNode embeddingNode = root.path("data").path(0).path("embedding");
            if (!embeddingNode.isArray() || embeddingNode.isEmpty()) {
                throw new AiUpstreamException(ErrorCode.EMBEDDING_ERROR,
                        "文本向量化失败，请稍后重试", "qwen embedding returned an empty vector");
            }
            float[] vector = new float[embeddingNode.size()];
            for (int i = 0; i < vector.length; i++) {
                vector[i] = (float) embeddingNode.get(i).asDouble();
            }
            return vector;
        } catch (AiUpstreamException ex) {
            throw ex;
        } catch (RestClientResponseException ex) {
            throw new AiUpstreamException(ErrorCode.EMBEDDING_ERROR, "文本向量化失败，请检查向量服务配置",
                    "qwen embedding HTTP " + ex.getStatusCode().value() + ": " + brief(ex.getResponseBodyAsString()));
        } catch (ResourceAccessException ex) {
            throw new AiUpstreamException(ErrorCode.EMBEDDING_ERROR, "文本向量化失败：无法连接向量服务",
                    "qwen embedding access error: " + brief(ex.getMessage()));
        } catch (RestClientException ex) {
            throw new AiUpstreamException(ErrorCode.EMBEDDING_ERROR, "文本向量化失败，请稍后重试",
                    "qwen embedding client error: " + brief(ex.getMessage()));
        } catch (IOException ex) {
            throw new AiUpstreamException(ErrorCode.EMBEDDING_ERROR, "文本向量化失败，请稍后重试",
                    "qwen embedding response parse error: " + brief(ex.getMessage()));
        }
    }

    private String brief(String value) {
        if (value == null) {
            return "";
        }
        String collapsed = value.replaceAll("\\s+", " ").trim();
        return collapsed.length() <= 300 ? collapsed : collapsed.substring(0, 300) + "...";
    }
}
