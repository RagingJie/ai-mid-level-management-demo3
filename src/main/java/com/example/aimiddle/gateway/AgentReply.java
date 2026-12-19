package com.example.aimiddle.gateway;

public record AgentReply(
        String provider,
        String model,
        String content,
        String finishReason,
        TokenUsage usage,
        long latencyMs) {
}
