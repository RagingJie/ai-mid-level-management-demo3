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
 * <p>
 * 关键设计：子类只需固定 providerName 并传入对应配置；本类统一向 baseUrl + "/chat/completions"
 * 发送非流式 POST 请求（Bearer API Key 鉴权），把响应中的 choices[0].message.content、finish_reason、
 * model 与 usage 转换为统一的 {@link AgentReply}；同时把 HTTP 状态码、超时、网络与解析错误
 * 映射为带统一 {@link ErrorCode} 的 {@link AiUpstreamException}，并区分对外提示与内部日志细节。
 */
public class OpenAiCompatibleAgentAdapter implements AgentGateway {

    /** 日志记录器：debug 记录请求摘要与成功响应指标，warn 记录上游失败的状态码与截断后的错误细节；不打印 API Key 与回答正文。 */
    private static final Logger log = LoggerFactory.getLogger(OpenAiCompatibleAgentAdapter.class);
    /** 内部错误细节的最大保留字符数；brief 超过该长度时截断并追加 "..."，避免超长响应体污染日志。 */
    private static final int DETAIL_MAX_LENGTH = 300;

    /** 底座标识（如 deepseek、qwen），写入 provider() 返回值、日志以及错误 detail 的前缀。 */
    private final String providerName;
    /** 去掉首尾空白后的配置模型名，作为请求体中的 model 字段；响应带回 model 时回复会优先使用响应值。 */
    private final String model;
    /** 全局 AI 配置，用于在请求未指定 temperature、maxTokens 时提供默认值。 */
    private final AiProperties aiProperties;
    /** Jackson 对象映射器，用于解析上游响应体的 JSON 以及错误响应体中的错误消息。 */
    private final ObjectMapper objectMapper;
    /** 预先构建好的 HTTP 客户端，已绑定 baseUrl、Bearer 鉴权头、JSON 请求工厂与超时配置，供每次 chat 复用。 */
    private final RestClient restClient;

    /**
     * 创建 OpenAI 兼容协议适配器并初始化 HTTP 客户端。
     * 要求 base-url 与 model 非空、api-key 非空；会去掉 model 与 api-key 的首尾空白，并移除 base-url 末尾多余的 /。
     *
     * @param providerName 底座标识，写入 provider() 返回值、日志与错误细节
     * @param config 该底座的连接配置（base-url、api-key、model）
     * @param aiProperties 全局 AI 配置，提供默认温度、默认最大 Token 数与连接/读取超时
     * @param objectMapper 用于解析响应的 Jackson 对象映射器
     * @throws IllegalStateException base-url、model 或 api-key 缺失时抛出，让应用启动阶段快速失败
     */
    protected OpenAiCompatibleAgentAdapter(String providerName, AiProperties.Provider config,
                                           AiProperties aiProperties, ObjectMapper objectMapper) {
        this.providerName = providerName;
        this.aiProperties = aiProperties;
        this.objectMapper = objectMapper;

        // 启动期校验：底座配置缺少 base-url、model 或 api-key 时直接抛出，避免带着错误配置运行
        if (config == null || !StringUtils.hasText(config.getBaseUrl()) || !StringUtils.hasText(config.getModel())) {
            throw new IllegalStateException("AI 底座 " + providerName + " 配置不完整：base-url 与 model 不能为空");
        }
        if (!StringUtils.hasText(config.getApiKey())) {
            throw new IllegalStateException("AI 底座 " + providerName + " 未配置 API Key，请设置对应环境变量后再启动");
        }
        // 保存去掉首尾空白后的模型名，请求体与 model() 都使用它
        this.model = config.getModel().trim();

        // 读取 base-url 并去掉末尾所有 /，避免与 /chat/completions 拼接时出现重复斜杠
        String baseUrl = config.getBaseUrl().trim();
        while (baseUrl.endsWith("/")) {
            baseUrl = baseUrl.substring(0, baseUrl.length() - 1);
        }

        // JDK HttpClient 负责建立连接的 connectTimeoutMs 超时
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(aiProperties.getConnectTimeoutMs()))
                .build();
        // Spring 请求工厂包装上述 HttpClient，并设置等待响应数据的读取超时 readTimeoutMs
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(Duration.ofMillis(aiProperties.getReadTimeoutMs()));

        // 构建并缓存 RestClient：固定 baseUrl、Bearer 鉴权头与请求工厂，后续每次 chat 复用
        this.restClient = RestClient.builder()
                .baseUrl(baseUrl)
                // 统一注入 Bearer 鉴权头；API Key 只出现在请求头中，不写入日志
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + config.getApiKey().trim())
                .requestFactory(requestFactory)
                .build();
    }

    /**
     * 返回底座标识。
     *
     * @return 构造时传入的 providerName，如 deepseek、qwen
     */
    @Override
    public String provider() {
        return providerName;
    }

    /**
     * 返回当前配置的模型名。
     *
     * @return 去掉首尾空白后的配置模型名
     */
    @Override
    public String model() {
        return model;
    }

    /**
     * 调用兼容接口的 /chat/completions，发起一次非流式对话并转换为统一回复。
     *
     * @param request 统一对话请求；temperature 或 maxTokens 为 null 时使用配置中的默认值
     * @return 统一回复，包含实际模型名、正文、结束原因、Token 用量与调用耗时
     * @throws AiUpstreamException 上游返回错误状态码、连接/读取失败、超时或响应无法解析时抛出
     */
    @Override
    public AgentReply chat(AgentRequest request) {
        // 记录起始纳秒时间，用于计算整个调用的毫秒耗时
        long started = System.nanoTime();

        // 按 OpenAI Chat Completions 协议组装请求体；LinkedHashMap 保持字段插入顺序，便于调试和排查
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("model", model);
        // 把内部消息对象映射为协议要求的 [{"role": ..., "content": ...}] 结构
        payload.put("messages", request.messages().stream().map(message -> {
            // 单条消息只包含协议定义的 role 与 content 两个字段
            Map<String, String> item = new LinkedHashMap<>();
            item.put("role", message.role());
            item.put("content", message.content());
            return item;
        }).toList());
        // 本适配器只发起非流式调用，一次性取回完整 JSON 响应
        payload.put("stream", false);
        // 采样温度：调用方未显式指定时回退到配置的默认值
        payload.put("temperature", request.temperature() != null
                ? request.temperature() : aiProperties.getDefaultTemperature());
        // 最大输出 Token 数：调用方未显式指定时回退到配置的默认值
        payload.put("max_tokens", request.maxTokens() != null
                ? request.maxTokens() : aiProperties.getDefaultMaxTokens());

        // 只记录消息条数与关键参数，不打印消息正文和 API Key
        log.debug("AI 底座请求 provider={} model={} messages={} temperature={} maxTokens={}",
                providerName, model, request.messages().size(),
                payload.get("temperature"), payload.get("max_tokens"));

        // 上游返回的原始 JSON 响应文本，交给 parseReply 进一步解析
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
            // 上游返回非 2xx 状态码：按状态码映射为统一错误码
            throw toUpstreamException(ex);
        } catch (ResourceAccessException ex) {
            // 连接失败、读取超时等 I/O 异常：进一步区分超时与普通网络错误
            throw toAccessException(ex);
        } catch (RestClientException ex) {
            // 其余 RestClient 异常统一归为底座调用失败，内部细节截断后写入 detail
            throw new AiUpstreamException(ErrorCode.AI_UPSTREAM_ERROR,
                    "无法连接 AI 底座，请检查网络或 base-url 配置",
                    providerName + " client error: " + brief(ex.getMessage()));
        }

        // 从开始组装请求到收到原始响应的毫秒耗时（不含后续 JSON 解析）
        long latencyMs = (System.nanoTime() - started) / 1_000_000;
        // 解析响应体并组装统一回复，同时把耗时写入回复
        AgentReply reply = parseReply(raw, latencyMs);
        // 记录成功响应的模型、结束原因、总 Token 数与耗时，不记录回答正文
        log.debug("AI 底座响应成功 provider={} model={} finishReason={} totalTokens={} latencyMs={}",
                providerName, reply.model(), reply.finishReason(), reply.usage().totalTokens(), reply.latencyMs());
        return reply;
    }

    /**
     * 解析兼容协议的 JSON 响应并转换为统一回复。
     * <p>
     * 读取 choices[0].message.content 作为正文、choices[0].finish_reason 作为结束原因；
     * 正文为空且 finish_reason 为 length 时，提示输出被 max_tokens 截断；usage 缺失时各项按 0 处理；
     * 响应中的 model 缺失时回退为配置的模型名。
     *
     * @param raw 上游响应体原文，为 null 时按空串解析
     * @param latencyMs 调用方已经计算好的毫秒耗时
     * @return 统一回复对象
     * @throws AiUpstreamException choices 缺失或为空、正文为空、或响应无法解析时抛出
     */
    private AgentReply parseReply(String raw, long latencyMs) {
        try {
            // 解析响应根节点；null 按空串处理，后续用 path 读取可安全应对缺失字段
            JsonNode root = objectMapper.readTree(raw == null ? "" : raw);
            // choices 是候选回复数组；协议约定至少有一个元素，这里只取第一条
            JsonNode choices = root.path("choices");
            if (!choices.isArray() || choices.isEmpty()) {
                throw new AiUpstreamException(ErrorCode.AI_UPSTREAM_ERROR,
                        ErrorCode.AI_UPSTREAM_ERROR.getDefaultMessage(),
                        providerName + " returned no choices");
            }
            // 第一条候选回复
            JsonNode first = choices.get(0);
            // 正文位于 choices[0].message.content，缺失时按空串处理
            String content = first.path("message").path("content").asText("");
            // 结束原因可能为 null；存在时转成文本，用于识别 length 截断
            String finishReason = first.hasNonNull("finish_reason")
                    ? first.get("finish_reason").asText() : null;
            if (!StringUtils.hasText(content)) {
                if ("length".equals(finishReason)) {
                    // 正文为空且 finish_reason=length：输出额度被耗尽，明确提示调大 max_tokens 后重试
                    throw new AiUpstreamException(ErrorCode.AI_UPSTREAM_ERROR,
                            "AI 底座输出被 max_tokens 截断，请增大 maxTokens 后重试",
                            providerName + " returned empty content (finish_reason=length, max_tokens may be too small)");
                }
                // 其他空正文情况：不暴露上游细节，提示稍后重试
                throw new AiUpstreamException(ErrorCode.AI_UPSTREAM_ERROR,
                        "AI 底座未返回有效内容，请稍后重试",
                        providerName + " returned empty content");
            }
            // 优先采用上游返回的实际模型名，缺失时回退为配置的模型名
            String actualModel = root.hasNonNull("model") ? root.get("model").asText() : model;
            // usage 节点可能不存在；path 读取缺失字段时，下方 asInt(0) 会得到 0
            JsonNode usageNode = root.path("usage");
            // 按协议字段取输入、输出和总 Token 数，缺失字段按 0 计
            TokenUsage usage = new TokenUsage(
                    usageNode.path("prompt_tokens").asInt(0),
                    usageNode.path("completion_tokens").asInt(0),
                    usageNode.path("total_tokens").asInt(0));
            return new AgentReply(providerName, actualModel, content, finishReason, usage, latencyMs);
        } catch (AiUpstreamException ex) {
            // 本方法已构造好的底座异常直接透传，避免被下面的 catch 重复包装
            throw ex;
        } catch (IOException | RuntimeException ex) {
            // JSON 解析失败或其他运行时异常：转换为“无法解析”，内部细节经 brief 折叠并截断
            throw new AiUpstreamException(ErrorCode.AI_UPSTREAM_ERROR,
                    "AI 底座返回内容无法解析，请稍后重试",
                    providerName + " response parse error: " + brief(ex.getMessage()));
        }
    }

    /**
     * 把上游 HTTP 错误响应映射为带统一错误码的 {@link AiUpstreamException}。
     * <ul>
     *     <li>401/403：归为 AI_UPSTREAM_AUTH_ERROR（API Key 无效、缺失或无权限）；</li>
     *     <li>402/429：归为 AI_UPSTREAM_RATE_LIMITED（限流或额度/余额不足）；</li>
     *     <li>400/404/422：归为 AI_UPSTREAM_ERROR，并提示检查模型名称或请求参数；</li>
     *     <li>其他状态码（如 5xx）：归为 AI_UPSTREAM_ERROR，使用该错误码的默认提示。</li>
     * </ul>
     * 对外只返回通用中文提示，上游错误消息经提取、折叠和截断后仅写入 detail 供服务端日志排查。
     *
     * @param ex Spring 抛出的上游 HTTP 响应异常，包含状态码与响应体
     * @return 映射后的底座调用异常
     */
    private AiUpstreamException toUpstreamException(RestClientResponseException ex) {
        // 上游返回的 HTTP 状态码
        int status = ex.getStatusCode().value();
        // 尽量从错误响应体中提取上游错误消息（已由 extractErrorMessage 截断）
        String providerMessage = extractErrorMessage(ex.getResponseBodyAsString());
        // 仅供服务端日志的细节：底座名 + 状态码 + 可选的上游消息
        String detail = providerName + " HTTP " + status + (providerMessage.isBlank() ? "" : ": " + providerMessage);
        // 失败时记录底座、状态码与内部细节，便于定位鉴权、限流或参数问题
        log.warn("AI 底座调用失败 provider={} status={} detail={}", providerName, status, detail);

        if (status == 401 || status == 403) {
            // 401/403：鉴权失败（API Key 无效、缺失或无权限）
            return new AiUpstreamException(ErrorCode.AI_UPSTREAM_AUTH_ERROR,
                    ErrorCode.AI_UPSTREAM_AUTH_ERROR.getDefaultMessage(), detail);
        }
        if (status == 402 || status == 429) {
            // 402/429：余额或额度不足、被限流，统一归为限流类错误
            return new AiUpstreamException(ErrorCode.AI_UPSTREAM_RATE_LIMITED,
                    ErrorCode.AI_UPSTREAM_RATE_LIMITED.getDefaultMessage(), detail);
        }
        if (status == 400 || status == 404 || status == 422) {
            // 400/404/422：通常是模型名、请求参数或接口路径有误，提示检查配置
            return new AiUpstreamException(ErrorCode.AI_UPSTREAM_ERROR,
                    "AI 底座拒绝了请求，请检查模型名称或请求参数", detail);
        }
        // 其他状态码（包括 5xx）：统一归为底座调用失败
        return new AiUpstreamException(ErrorCode.AI_UPSTREAM_ERROR,
                ErrorCode.AI_UPSTREAM_ERROR.getDefaultMessage(), detail);
    }

    /**
     * 把资源访问异常（连接失败、读取超时等 I/O 问题）转换为统一异常。
     * 通过 {@link #isTimeout(Throwable)} 判断异常链中是否有超时迹象：
     * 是则归为 AI_UPSTREAM_TIMEOUT，否则归为 AI_UPSTREAM_ERROR。
     *
     * @param ex Spring 包装的底层资源访问异常
     * @return 映射后的底座调用异常
     */
    private AiUpstreamException toAccessException(ResourceAccessException ex) {
        if (isTimeout(ex)) {
            // 异常链中存在超时迹象：归为 AI_UPSTREAM_TIMEOUT
            return new AiUpstreamException(ErrorCode.AI_UPSTREAM_TIMEOUT,
                    ErrorCode.AI_UPSTREAM_TIMEOUT.getDefaultMessage(),
                    providerName + " request timeout: " + brief(ex.getMessage()));
        }
        // 并非超时：按无法连接底座处理，提示检查网络或 base-url
        return new AiUpstreamException(ErrorCode.AI_UPSTREAM_ERROR,
                "无法连接 AI 底座，请检查网络或 base-url 配置",
                providerName + " access error: " + brief(ex.getMessage()));
    }

    /**
     * 判断异常链中是否存在超时迹象。
     * 从当前异常开始沿 getCause() 逐层向下检查：异常类型为 SocketTimeoutException 或 HttpTimeoutException，
     * 或异常消息（转为小写后）包含 "timed out"，任一条件满足即认定为超时。
     *
     * @param throwable 待检查的异常，可为 null
     * @return 异常链中存在超时迹象返回 true，否则返回 false
     */
    private boolean isTimeout(Throwable throwable) {
        // 从最外层异常开始沿 cause 链向下遍历，避免包装异常掩盖真实的超时原因
        Throwable current = throwable;
        while (current != null) {
            if (current instanceof SocketTimeoutException || current instanceof HttpTimeoutException) {
                return true;
            }
            // 有些超时只体现在异常消息里，因此额外做不区分大小写的关键字匹配
            String message = current.getMessage();
            if (message != null && message.toLowerCase(Locale.ROOT).contains("timed out")) {
                return true;
            }
            // 继续检查下一层原因
            current = current.getCause();
        }
        return false;
    }

    /**
     * 从上游错误响应体中提取可读的错误消息，仅用于内部 detail。
     * 优先取 JSON 的 error.message，其次取顶层 message；响应体不是合法 JSON 或没有 message 字段时，
     * 回退为对原始响应体做空白折叠与截断。
     *
     * @param body 上游错误响应体原文，可为 null 或空串
     * @return 截断后的错误消息；响应体为空时返回空串
     */
    private String extractErrorMessage(String body) {
        if (!StringUtils.hasText(body)) {
            return "";
        }
        try {
            // 先尝试把错误响应体按 JSON 解析
            JsonNode root = objectMapper.readTree(body);
            // 常见格式一：{"error": {"message": "..."}}
            JsonNode error = root.path("error");
            if (error.isObject() && error.hasNonNull("message")) {
                return brief(error.get("message").asText());
            }
            // 常见格式二：顶层直接带 message 字段
            if (root.hasNonNull("message")) {
                return brief(root.get("message").asText());
            }
        } catch (IOException ignored) {
            // 非 JSON 错误体，走截断兜底
        }
        // 兜底：直接对原始响应体做空白折叠和截断
        return brief(body);
    }

    /**
     * 压缩并截断内部错误细节。
     * 把连续空白（换行、制表符等）折叠为单个空格并去掉首尾空白；
     * 长度超过 DETAIL_MAX_LENGTH（300）时只保留前 300 个字符并追加 "..."。
     *
     * @param value 原始文本，可为 null
     * @return 处理后适合单行日志的文本；value 为 null 时返回空串
     */
    private String brief(String value) {
        if (value == null) {
            return "";
        }
        // 将连续空白压成单个空格并去掉首尾空白，避免错误细节中的换行打乱日志
        String collapsed = value.replaceAll("\\s+", " ").trim();
        // 未超出上限时原样返回；超出时截取前 300 个字符并追加省略号
        return collapsed.length() <= DETAIL_MAX_LENGTH ? collapsed : collapsed.substring(0, DETAIL_MAX_LENGTH) + "...";
    }
}
