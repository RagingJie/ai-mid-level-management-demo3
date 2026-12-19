package com.example.aimiddle.log;

import java.time.LocalDateTime;

public record CallLog(
        Long id,
        String traceId,
        String scene,
        String method,
        String path,
        String provider,
        String model,
        String status,
        Integer httpStatus,
        Long latencyMs,
        Integer promptTokens,
        Integer completionTokens,
        Integer totalTokens,
        String requestSummary,
        String responseSummary,
        Boolean sensitiveHit,
        Integer errorCode,
        String errorMessage,
        LocalDateTime createdAt) {
}
