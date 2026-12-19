package com.example.aimiddle.log;

import com.example.aimiddle.common.ApiException;
import com.example.aimiddle.common.ErrorCode;
import com.example.aimiddle.common.TraceContext;
import com.example.aimiddle.config.SecurityProperties;
import com.example.aimiddle.gateway.TokenUsage;
import com.example.aimiddle.security.OutputSanitizer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;

@Service
public class CallLogService {

    private static final Logger log = LoggerFactory.getLogger(CallLogService.class);

    private final CallLogRepository repository;
    private final OutputSanitizer outputSanitizer;
    private final SecurityProperties securityProperties;

    public CallLogService(CallLogRepository repository, OutputSanitizer outputSanitizer,
                          SecurityProperties securityProperties) {
        this.repository = repository;
        this.outputSanitizer = outputSanitizer;
        this.securityProperties = securityProperties;
    }

    /**
     * 写入调用日志。日志写入失败不影响主业务结果；写入前统一脱敏并截断，绝不记录 API Key。
     */
    public void record(CallLogCommand command) {
        try {
            TokenUsage usage = command.usage();
            CallLog row = new CallLog(
                    null,
                    TraceContext.getOrCreate(),
                    command.scene(),
                    command.method(),
                    cut(command.path(), 255),
                    cut(command.provider(), 32),
                    cut(command.model(), 128),
                    command.status(),
                    command.httpStatus(),
                    command.latencyMs(),
                    usage == null ? null : usage.promptTokens(),
                    usage == null ? null : usage.completionTokens(),
                    usage == null ? null : usage.totalTokens(),
                    safeSummary(command.requestSummary()),
                    safeSummary(command.responseSummary()),
                    command.sensitiveHit(),
                    command.errorCode(),
                    safeSummary(command.errorMessage()),
                    LocalDateTime.now());
            repository.insert(row);
        } catch (Exception ex) {
            log.warn("写入调用日志失败 traceId={} reason={}", TraceContext.getOrCreate(), ex.getMessage());
        }
    }

    public CallLogPage query(int page, int size, String scene, String status, String traceId) {
        if (page < 1) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "page 必须大于等于 1");
        }
        if (size < 1 || size > 100) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "size 必须在 1 到 100 之间");
        }
        String sceneFilter = normalizeFilter(scene);
        String statusFilter = normalizeFilter(status);
        String traceFilter = normalizeFilter(traceId);
        long total = repository.count(sceneFilter, statusFilter, traceFilter);
        return new CallLogPage(page, size, total,
                repository.findPage(page, size, sceneFilter, statusFilter, traceFilter));
    }

    private String safeSummary(String text) {
        return outputSanitizer.sanitizeAndTruncate(text, securityProperties.getSummaryMaxLength());
    }

    private String normalizeFilter(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }

    private String cut(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }
}
