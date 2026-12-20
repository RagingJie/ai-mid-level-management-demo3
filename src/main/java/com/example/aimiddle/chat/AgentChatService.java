package com.example.aimiddle.chat;

import com.example.aimiddle.common.ApiException;
import com.example.aimiddle.common.ErrorCode;
import com.example.aimiddle.common.TraceContext;
import com.example.aimiddle.gateway.AgentGateway;
import com.example.aimiddle.gateway.AgentReply;
import com.example.aimiddle.gateway.AgentRequest;
import com.example.aimiddle.gateway.AiUpstreamException;
import com.example.aimiddle.gateway.ChatMessage;
import com.example.aimiddle.gateway.TokenUsage;
import com.example.aimiddle.log.CallLogCommand;
import com.example.aimiddle.log.CallLogService;
import com.example.aimiddle.security.OutputSanitizer;
import com.example.aimiddle.security.SensitiveWordFilter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 对话业务服务：负责统一 Agent 对话接口（POST /api/v1/agent/chat）的业务编排。
 *
 * <p>处理流程：
 * <ol>
 *   <li>校验消息列表非空，且最后一条消息的角色必须是 {@code user}；</li>
 *   <li>对全部消息内容做敏感词检查，任意一条命中就在调用底座前拦截：记录一条
 *       {@code BLOCKED} 调用日志（{@code sensitiveHit=true}、{@code responseSummary=null}），
 *       并抛出 {@code SENSITIVE_CONTENT} 异常；</li>
 *   <li>未命中时通过 {@link AgentGateway} 调用 AI 底座，并对模型回答做统一出口净化
 *       （先脱敏 PII，再替换敏感词）；</li>
 *   <li>成功时记录 {@code SUCCESS} 调用日志并返回净化后的回复；底座异常
 *       （{@link AiUpstreamException}）或其它运行时异常会记录 {@code FAILED} 调用日志
 *       （{@code responseSummary=null}）后原样抛出。</li>
 * </ol>
 *
 * <p>调用日志中的摘要脱敏、截断统一由 {@link CallLogService} 完成，本类只负责组装
 * {@link CallLogCommand}。注意：返回的 {@link AgentReply#latencyMs()} 是底座调用耗时，
 * 而日志的 {@code latencyMs} 是本次业务处理的整体耗时。
 */
@Service
public class AgentChatService {

    /**
     * 本类日志记录器：只输出状态、错误码等摘要信息，不打印用户消息原文或模型回答正文。
     */
    private static final Logger log = LoggerFactory.getLogger(AgentChatService.class);
    /**
     * 调用日志中的场景标识：对话接口固定为 CHAT（调用日志共有 CHAT、RAG_ASK、STUDENT_PROFILE 三种场景）。
     */
    private static final String SCENE = "CHAT";
    /**
     * 调用日志中记录的 HTTP 方法：对话接口固定为 POST。
     */
    private static final String METHOD = "POST";
    /**
     * 调用日志中记录的入口路径：对话接口固定为 /api/v1/agent/chat。
     */
    private static final String PATH = "/api/v1/agent/chat";

    /**
     * 统一 AI 底座网关：屏蔽 mock、DeepSeek、Qwen 等具体适配器差异，业务层只依赖此接口。
     */
    private final AgentGateway agentGateway;
    /**
     * 输入敏感词过滤器：在调用底座前检查全部消息内容，命中即拦截。
     */
    private final SensitiveWordFilter sensitiveWordFilter;
    /**
     * 统一出口净化器：先做 PII 脱敏，再替换敏感词；用于净化模型回答以及异常日志摘要。
     */
    private final OutputSanitizer outputSanitizer;
    /**
     * 调用日志服务：负责把调用日志写入数据库，写入前统一脱敏并截断摘要；写入失败不影响主业务。
     */
    private final CallLogService callLogService;

    /**
     * 构造器：由 Spring 注入对话所需的网关、安全组件与日志服务。
     *
     * @param agentGateway        统一 AI 底座网关
     * @param sensitiveWordFilter 输入敏感词过滤器
     * @param outputSanitizer     统一出口净化器
     * @param callLogService      调用日志服务
     */
    public AgentChatService(AgentGateway agentGateway, SensitiveWordFilter sensitiveWordFilter,
                            OutputSanitizer outputSanitizer, CallLogService callLogService) {
        this.agentGateway = agentGateway;
        this.sensitiveWordFilter = sensitiveWordFilter;
        this.outputSanitizer = outputSanitizer;
        this.callLogService = callLogService;
    }

    /**
     * 处理一次对话请求：校验入参、做输入敏感词拦截、调用底座、净化回答并记录调用日志。
     *
     * @param request 对话请求体，包含按顺序排列的消息列表以及可选的 temperature、maxTokens
     * @return 净化后的回复：content 已做 PII 脱敏与敏感词替换；latencyMs 为底座调用耗时
     * @throws ApiException        messages 为空或最后一条消息的角色不是 user（VALIDATION_ERROR），
     *                             或者输入命中敏感词（SENSITIVE_CONTENT，HTTP 422），且不会调用底座
     * @throws AiUpstreamException 底座调用失败（鉴权、限流、超时、上游错误等），记录 FAILED 日志后原样抛出
     * @throws RuntimeException    其它运行时异常，记录 FAILED（INTERNAL_ERROR）日志后原样抛出
     */
    public AgentReply chat(ChatRequest request) {
        // 方法开始时记录纳秒时间戳，用于计算本次请求在日志中的整体耗时（毫秒）
        long started = System.nanoTime();
        // 确保当前线程已有链路追踪 ID（没有则新建），使响应、业务日志与调用日志使用同一个 traceId
        TraceContext.getOrCreate();

        // 按对话顺序取出消息列表，最后一条必须由用户发出
        List<ChatMessage> messages = request.messages();
        // 业务层再次校验消息列表非空，避免空列表在取最后一条消息时出错
        if (messages == null || messages.isEmpty()) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "messages 不能为空");
        }
        // 最后一条消息代表本轮用户输入，因此角色必须是 user
        if (!"user".equals(messages.get(messages.size() - 1).role())) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "最后一条消息的 role 必须为 user");
        }

        // 输入敏感词命中标记：所有角色的消息内容都会检查，只要任意一条命中就为 true
        boolean sensitiveHit = messages.stream()
                .anyMatch(message -> sensitiveWordFilter.containsSensitiveWord(message.content()));
        // 请求摘要原文：把消息拼成 "[role] content" 的逐行文本，写入日志时再由日志服务脱敏并截断
        String requestSummary = summarize(messages);

        // 命中敏感词：不调用底座，先记录 BLOCKED 日志（usage 与 responseSummary 为 null，sensitiveHit 为 true）
        if (sensitiveHit) {
            callLogService.record(CallLogCommand.blocked(SCENE, METHOD, PATH,
                    agentGateway.provider(), agentGateway.model(), elapsedMs(started),
                    ErrorCode.SENSITIVE_CONTENT.getHttpStatus().value(), ErrorCode.SENSITIVE_CONTENT.getCode(),
                    requestSummary, "输入命中敏感词，已在调用底座前拦截"));
            // 告警日志只记录 traceId，不打印命中的敏感词
            log.warn("[CHAT] 输入命中敏感词，已在调用底座前拦截 traceId={}", TraceContext.getOrCreate());
            throw new ApiException(ErrorCode.SENSITIVE_CONTENT);
        }

        try {
            // 底座返回的原始回复：其 content 还没有净化，不能直接返回给调用方
            AgentReply rawReply = agentGateway.chat(
                    new AgentRequest(messages, request.temperature(), request.maxTokens()));
            // 对模型回答统一做出口净化：先脱敏 PII，再替换敏感词
            String safeContent = outputSanitizer.sanitize(rawReply.content());
            // token 用量为空时用全 0 兜底，避免后续空指针并保证成功日志有值
            TokenUsage usage = rawReply.usage() == null ? TokenUsage.zero() : rawReply.usage();
            // 用净化后的正文重新组装对外回复，其余元数据（provider、model、finishReason、耗时）沿用底座返回值
            AgentReply safeReply = new AgentReply(rawReply.provider(), rawReply.model(), safeContent,
                    rawReply.finishReason(), usage, rawReply.latencyMs());
            // 写入 SUCCESS 日志：响应摘要使用净化后的正文，避免日志中残留明文 PII 或敏感词
            callLogService.record(CallLogCommand.success(SCENE, METHOD, PATH,
                    safeReply.provider(), safeReply.model(), elapsedMs(started), usage,
                    requestSummary, safeContent));
            // 业务摘要日志只打印模型标识、token 数与耗时，不打印回答正文
            log.info("[CHAT] 对话成功 traceId={} provider={} model={} totalTokens={} 底座耗时={}ms",
                    TraceContext.getOrCreate(), safeReply.provider(), safeReply.model(),
                    usage.totalTokens(), safeReply.latencyMs());
            return safeReply;
        } catch (AiUpstreamException ex) {
            // 底座调用已知失败（鉴权、限流、超时等）：错误码取异常携带的业务码，详情只写入（脱敏后的）调用日志
            recordFailure(started, requestSummary, ex.getErrorCode(), ex.getDetail());
            log.warn("[CHAT] 对话失败 traceId={} code={} message={}",
                    TraceContext.getOrCreate(), ex.getErrorCode().getCode(), ex.getMessage());
            throw ex;
        } catch (RuntimeException ex) {
            // 除 AiUpstreamException 之外的运行时异常（可能来自网关、出口净化等步骤）：统一记为 INTERNAL_ERROR，详情交由日志服务脱敏截断
            recordFailure(started, requestSummary, ErrorCode.INTERNAL_ERROR, ex.getMessage());
            // 告警日志中的异常信息同样先脱敏并截断到 300 字符，避免泄露敏感内容
            log.warn("[CHAT] 对话异常 traceId={} code={} message={}", TraceContext.getOrCreate(),
                    ErrorCode.INTERNAL_ERROR.getCode(), outputSanitizer.sanitizeAndTruncate(ex.getMessage(), 300));
            throw ex;
        }
    }

    /**
     * 记录一条 FAILED 调用日志（底座调用失败或后续处理抛出异常时使用）。
     * 对应的工厂方法会把 status 设为 FAILED、sensitiveHit 设为 false，usage 与 responseSummary 设为 null；
     * 错误码同时决定日志的 errorCode 与 httpStatus。
     *
     * @param started        方法开始时的 System.nanoTime() 纳秒值，用于计算整体耗时
     * @param requestSummary 尚未脱敏的请求摘要原文
     * @param errorCode      错误码（底座异常对应业务码，其它异常为 INTERNAL_ERROR）
     * @param detail         失败详情（可能含上游原始信息，落库前由日志服务统一脱敏并截断）
     */
    private void recordFailure(long started, String requestSummary, ErrorCode errorCode, String detail) {
        // 底座标识与模型名仍按配置写入日志；耗时取从方法开始到此刻的整体耗时
        callLogService.record(CallLogCommand.failed(SCENE, METHOD, PATH,
                agentGateway.provider(), agentGateway.model(), elapsedMs(started),
                errorCode.getHttpStatus().value(), errorCode.getCode(), requestSummary, detail));
    }

    /**
     * 把消息列表拼成日志用的请求摘要：每条消息占一行，格式为 "[角色] 内容"，行与行之间用换行符分隔。
     * 这里不做脱敏与截断，交由 CallLogService 统一处理。
     *
     * @param messages 按对话顺序排列的消息列表
     * @return 形如 "[system] ...\n[user] ..." 的摘要文本；空列表时返回空字符串
     */
    private String summarize(List<ChatMessage> messages) {
        // 用于逐条拼接摘要的可变字符串缓冲
        StringBuilder summary = new StringBuilder();
        // 逐条追加 "[role] content"，从第二条起先在末尾补一个换行符
        for (ChatMessage message : messages) {
            if (!summary.isEmpty()) {
                summary.append('\n');
            }
            summary.append('[').append(message.role()).append("] ").append(message.content());
        }
        return summary.toString();
    }

    /**
     * 计算从起始时间到当前的毫秒耗时。
     *
     * @param startedNanos 起始时刻的 System.nanoTime() 值（纳秒）
     * @return 经过的毫秒数（纳秒差除以 1_000_000，向下取整）
     */
    private long elapsedMs(long startedNanos) {
        return (System.nanoTime() - startedNanos) / 1_000_000;
    }
}
