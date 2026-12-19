package com.example.aimiddle.log;

import com.example.aimiddle.gateway.TokenUsage;

/**
 * 业务层写入调用日志时使用的命令对象。
 */
public record CallLogCommand(
        String scene,
        String method,
        String path,
        String provider,
        String model,
        String status,
        int httpStatus,
        long latencyMs,
        TokenUsage usage,
        String requestSummary,
        String responseSummary,
        boolean sensitiveHit,
        Integer errorCode,
        String errorMessage) {

    public static CallLogCommand success(String scene, String method, String path, String provider, String model,
                                         long latencyMs, TokenUsage usage, String requestSummary, String responseSummary) {
        return new CallLogCommand(scene, method, path, provider, model, "SUCCESS", 200, latencyMs,
                usage, requestSummary, responseSummary, false, null, null);
    }

    public static CallLogCommand blocked(String scene, String method, String path, String provider, String model,
                                         long latencyMs, int httpStatus, int errorCode, String requestSummary,
                                         String errorMessage) {
        return new CallLogCommand(scene, method, path, provider, model, "BLOCKED", httpStatus, latencyMs,
                null, requestSummary, null, true, errorCode, errorMessage);
    }

    public static CallLogCommand failed(String scene, String method, String path, String provider, String model,
                                        long latencyMs, int httpStatus, int errorCode, String requestSummary,
                                        String errorMessage) {
        return new CallLogCommand(scene, method, path, provider, model, "FAILED", httpStatus, latencyMs,
                null, requestSummary, null, false, errorCode, errorMessage);
    }
}
