package com.example.aimiddle.gateway;

import java.util.List;

public record AgentRequest(List<ChatMessage> messages, Double temperature, Integer maxTokens) {
}
