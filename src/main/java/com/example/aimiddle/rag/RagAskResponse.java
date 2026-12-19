package com.example.aimiddle.rag;

import com.example.aimiddle.gateway.TokenUsage;

import java.util.List;

public record RagAskResponse(
        String answer,
        String provider,
        String model,
        TokenUsage usage,
        long latencyMs,
        List<RagSearchResult> citations) {
}
