package com.example.aimiddle.gateway;

public record TokenUsage(int promptTokens, int completionTokens, int totalTokens) {

    public static TokenUsage zero() {
        return new TokenUsage(0, 0, 0);
    }
}
