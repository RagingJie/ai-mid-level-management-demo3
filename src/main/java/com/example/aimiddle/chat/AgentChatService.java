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

@Service
public class AgentChatService {

    private static final Logger log = LoggerFactory.getLogger(AgentChatService.class);
    private static final String SCENE = "CHAT";
    private static final String METHOD = "POST";
    private static final String PATH = "/api/v1/agent/chat";

    private final AgentGateway agentGateway;
    private final SensitiveWordFilter sensitiveWordFilter;
    private final OutputSanitizer outputSanitizer;
    private final CallLogService callLogService;

    public AgentChatService(AgentGateway agentGateway, SensitiveWordFilter sensitiveWordFilter,
                            OutputSanitizer outputSanitizer, CallLogService callLogService) {
        this.agentGateway = agentGateway;
        this.sensitiveWordFilter = sensitiveWordFilter;
        this.outputSanitizer = outputSanitizer;
        this.callLogService = callLogService;
    }

    public AgentReply chat(ChatRequest request) {
        long started = System.nanoTime();
        TraceContext.getOrCreate();

        List<ChatMessage> messages = request.messages();
        if (messages == null || messages.isEmpty()) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "messages 不能为空");
        }
        if (!"user".equals(messages.get(messages.size() - 1).role())) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "最后一条消息的 role 必须为 user");
        }

        boolean sensitiveHit = messages.stream()
                .anyMatch(message -> sensitiveWordFilter.containsSensitiveWord(message.content()));
        String requestSummary = summarize(messages);

        if (sensitiveHit) {
            callLogService.record(CallLogCommand.blocked(SCENE, METHOD, PATH,
                    agentGateway.provider(), agentGateway.model(), elapsedMs(started),
                    ErrorCode.SENSITIVE_CONTENT.getHttpStatus().value(), ErrorCode.SENSITIVE_CONTENT.getCode(),
                    requestSummary, "输入命中敏感词，已在调用底座前拦截"));
            log.warn("[CHAT] 输入命中敏感词，已在调用底座前拦截 traceId={}", TraceContext.getOrCreate());
            throw new ApiException(ErrorCode.SENSITIVE_CONTENT);
        }

        try {
            AgentReply rawReply = agentGateway.chat(
                    new AgentRequest(messages, request.temperature(), request.maxTokens()));
            String safeContent = outputSanitizer.sanitize(rawReply.content());
            TokenUsage usage = rawReply.usage() == null ? TokenUsage.zero() : rawReply.usage();
            AgentReply safeReply = new AgentReply(rawReply.provider(), rawReply.model(), safeContent,
                    rawReply.finishReason(), usage, rawReply.latencyMs());
            callLogService.record(CallLogCommand.success(SCENE, METHOD, PATH,
                    safeReply.provider(), safeReply.model(), elapsedMs(started), usage,
                    requestSummary, safeContent));
            log.info("[CHAT] 对话成功 traceId={} provider={} model={} totalTokens={} 底座耗时={}ms",
                    TraceContext.getOrCreate(), safeReply.provider(), safeReply.model(),
                    usage.totalTokens(), safeReply.latencyMs());
            return safeReply;
        } catch (AiUpstreamException ex) {
            recordFailure(started, requestSummary, ex.getErrorCode(), ex.getDetail());
            log.warn("[CHAT] 对话失败 traceId={} code={} message={}",
                    TraceContext.getOrCreate(), ex.getErrorCode().getCode(), ex.getMessage());
            throw ex;
        } catch (RuntimeException ex) {
            recordFailure(started, requestSummary, ErrorCode.INTERNAL_ERROR, ex.getMessage());
            log.warn("[CHAT] 对话异常 traceId={} code={} message={}", TraceContext.getOrCreate(),
                    ErrorCode.INTERNAL_ERROR.getCode(), outputSanitizer.sanitizeAndTruncate(ex.getMessage(), 300));
            throw ex;
        }
    }

    private void recordFailure(long started, String requestSummary, ErrorCode errorCode, String detail) {
        callLogService.record(CallLogCommand.failed(SCENE, METHOD, PATH,
                agentGateway.provider(), agentGateway.model(), elapsedMs(started),
                errorCode.getHttpStatus().value(), errorCode.getCode(), requestSummary, detail));
    }

    private String summarize(List<ChatMessage> messages) {
        StringBuilder summary = new StringBuilder();
        for (ChatMessage message : messages) {
            if (!summary.isEmpty()) {
                summary.append('\n');
            }
            summary.append('[').append(message.role()).append("] ").append(message.content());
        }
        return summary.toString();
    }

    private long elapsedMs(long startedNanos) {
        return (System.nanoTime() - startedNanos) / 1_000_000;
    }
}
