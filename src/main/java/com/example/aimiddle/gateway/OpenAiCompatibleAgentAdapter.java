package com.example.aimiddle.gateway;

import com.example.aimiddle.common.ErrorCode;
import com.example.aimiddle.config.AiProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
import java.net.http.HttpTimeoutException;
import java.net.SocketTimeoutException;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * OpenAI Chat Completions 兼容协议的通用适配器。
 * DeepSeek、Qwen（DashScope 兼容模式）等提供兼容接口的底座均可复用。
 */
public class OpenAiCompatibleAgentAdapter implements AgentGateway {

    private static final Logger log = LoggerFactory.getLogger(OpenAiCompatibleAgentAdapter.class);
    private static final int DETAIL_MAX_LENGTH = 300;

    private final String providerName;
    private final String model;
    private final AiProperties aiProperties;
    private final ObjectMapper objectMapper;
    private final RestClient restClient;

    protected OpenAiCompatibleAgentAdapter(String providerName, AiProperties.Provider config,
                                           AiProperties aiProperties, ObjectMapper objectMapper) {
        this.providerName = providerName;
        this.aiProperties = aiProperties;
        this.objectMapper = objectMapper;

        if (config == null || !StringUtils.hasText(config.getBaseUrl()) || !StringUtils.hasText(config.getModel())) {
            throw new IllegalStateException("AI 底座 " + providerName + " 配置不完整：base-url 与 model 不能为空");
        }
        if (!StringUtils.hasText(config.getApiKey())) {
            throw new IllegalStateException("AI 底座 " + providerName + " 未配置 API Key，请设置对应环境变量后再启动");
        }
        this.model = config.getModel().trim();

        String baseUrl = config.getBaseUrl().trim();
        while (baseUrl.endsWith("/")) {
            baseUrl = baseUrl.substring(0, baseUrl.length() - 1);
        }

        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(aiProperties.getConnectTimeoutMs()))
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(Duration.ofMillis(aiProperties.getReadTimeoutMs()));

        this.restClient = RestClient.builder()
                .baseUrl(baseUrl)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + config.getApiKey().trim())
                .requestFactory(requestFactory)
                .build();
    }

    @Override
    public String provider() {
        return providerName;
    }

    @Override
    public String model() {
        return model;
    }

    @Override
    public AgentReply chat(AgentRequest request) {
        long started = System.nanoTime();

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("model", model);
        payload.put("messages", request.messages().stream().map(message -> {
            Map<String, String> item = new LinkedHashMap<>();
            item.put("role", message.role());
            item.put("content", message.content());
            return item;
        }).toList());
        payload.put("stream", false);
        payload.put("temperature", request.temperature() != null
                ? request.temperature() : aiProperties.getDefaultTemperature());
        payload.put("max_tokens", request.maxTokens() != null
                ? request.maxTokens() : aiProperties.getDefaultMaxTokens());

        log.debug("AI 底座请求 provider={} model={} messages={} temperature={} maxTokens={}",
                providerName, model, request.messages().size(),
                payload.get("temperature"), payload.get("max_tokens"));

        String raw;
        try {
            raw = restClient.post()
                    .uri("/chat/completions")
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(payload)
                    .retrieve()
                    .body(String.class);
        } catch (RestClientResponseException ex) {
            throw toUpstreamException(ex);
        } catch (ResourceAccessException ex) {
            throw toAccessException(ex);
        } catch (RestClientException ex) {
            throw new AiUpstreamException(ErrorCode.AI_UPSTREAM_ERROR,
                    "无法连接 AI 底座，请检查网络或 base-url 配置",
                    providerName + " client error: " + brief(ex.getMessage()));
        }

        long latencyMs = (System.nanoTime() - started) / 1_000_000;
        AgentReply reply = parseReply(raw, latencyMs);
        log.debug("AI 底座响应成功 provider={} model={} finishReason={} totalTokens={} latencyMs={}",
                providerName, reply.model(), reply.finishReason(), reply.usage().totalTokens(), reply.latencyMs());
        return reply;
    }

    private AgentReply parseReply(String raw, long latencyMs) {
        try {
            JsonNode root = objectMapper.readTree(raw == null ? "" : raw);
            JsonNode choices = root.path("choices");
            if (!choices.isArray() || choices.isEmpty()) {
                throw new AiUpstreamException(ErrorCode.AI_UPSTREAM_ERROR,
                        ErrorCode.AI_UPSTREAM_ERROR.getDefaultMessage(),
                        providerName + " returned no choices");
            }
            JsonNode first = choices.get(0);
            String content = first.path("message").path("content").asText("");
            String finishReason = first.hasNonNull("finish_reason")
                    ? first.get("finish_reason").asText() : null;
            if (!StringUtils.hasText(content)) {
                if ("length".equals(finishReason)) {
                    throw new AiUpstreamException(ErrorCode.AI_UPSTREAM_ERROR,
                            "AI 底座输出被 max_tokens 截断，请增大 maxTokens 后重试",
                            providerName + " returned empty content (finish_reason=length, max_tokens may be too small)");
                }
                throw new AiUpstreamException(ErrorCode.AI_UPSTREAM_ERROR,
                        "AI 底座未返回有效内容，请稍后重试",
                        providerName + " returned empty content");
            }
            String actualModel = root.hasNonNull("model") ? root.get("model").asText() : model;
            JsonNode usageNode = root.path("usage");
            TokenUsage usage = new TokenUsage(
                    usageNode.path("prompt_tokens").asInt(0),
                    usageNode.path("completion_tokens").asInt(0),
                    usageNode.path("total_tokens").asInt(0));
            return new AgentReply(providerName, actualModel, content, finishReason, usage, latencyMs);
        } catch (AiUpstreamException ex) {
            throw ex;
        } catch (IOException | RuntimeException ex) {
            throw new AiUpstreamException(ErrorCode.AI_UPSTREAM_ERROR,
                    "AI 底座返回内容无法解析，请稍后重试",
                    providerName + " response parse error: " + brief(ex.getMessage()));
        }
    }

    private AiUpstreamException toUpstreamException(RestClientResponseException ex) {
        int status = ex.getStatusCode().value();
        String providerMessage = extractErrorMessage(ex.getResponseBodyAsString());
        String detail = providerName + " HTTP " + status + (providerMessage.isBlank() ? "" : ": " + providerMessage);
        log.warn("AI 底座调用失败 provider={} status={} detail={}", providerName, status, detail);

        if (status == 401 || status == 403) {
            return new AiUpstreamException(ErrorCode.AI_UPSTREAM_AUTH_ERROR,
                    ErrorCode.AI_UPSTREAM_AUTH_ERROR.getDefaultMessage(), detail);
        }
        if (status == 402 || status == 429) {
            return new AiUpstreamException(ErrorCode.AI_UPSTREAM_RATE_LIMITED,
                    ErrorCode.AI_UPSTREAM_RATE_LIMITED.getDefaultMessage(), detail);
        }
        if (status == 400 || status == 404 || status == 422) {
            return new AiUpstreamException(ErrorCode.AI_UPSTREAM_ERROR,
                    "AI 底座拒绝了请求，请检查模型名称或请求参数", detail);
        }
        return new AiUpstreamException(ErrorCode.AI_UPSTREAM_ERROR,
                ErrorCode.AI_UPSTREAM_ERROR.getDefaultMessage(), detail);
    }

    private AiUpstreamException toAccessException(ResourceAccessException ex) {
        if (isTimeout(ex)) {
            return new AiUpstreamException(ErrorCode.AI_UPSTREAM_TIMEOUT,
                    ErrorCode.AI_UPSTREAM_TIMEOUT.getDefaultMessage(),
                    providerName + " request timeout: " + brief(ex.getMessage()));
        }
        return new AiUpstreamException(ErrorCode.AI_UPSTREAM_ERROR,
                "无法连接 AI 底座，请检查网络或 base-url 配置",
                providerName + " access error: " + brief(ex.getMessage()));
    }

    private boolean isTimeout(Throwable throwable) {
        Throwable current = throwable;
        while (current != null) {
            if (current instanceof SocketTimeoutException || current instanceof HttpTimeoutException) {
                return true;
            }
            String message = current.getMessage();
            if (message != null && message.toLowerCase(Locale.ROOT).contains("timed out")) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private String extractErrorMessage(String body) {
        if (!StringUtils.hasText(body)) {
            return "";
        }
        try {
            JsonNode root = objectMapper.readTree(body);
            JsonNode error = root.path("error");
            if (error.isObject() && error.hasNonNull("message")) {
                return brief(error.get("message").asText());
            }
            if (root.hasNonNull("message")) {
                return brief(root.get("message").asText());
            }
        } catch (IOException ignored) {
            // 非 JSON 错误体，走截断兜底
        }
        return brief(body);
    }

    private String brief(String value) {
        if (value == null) {
            return "";
        }
        String collapsed = value.replaceAll("\\s+", " ").trim();
        return collapsed.length() <= DETAIL_MAX_LENGTH ? collapsed : collapsed.substring(0, DETAIL_MAX_LENGTH) + "...";
    }
}
