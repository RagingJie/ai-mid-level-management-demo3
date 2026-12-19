package com.example.aimiddle.common;

import com.example.aimiddle.gateway.AgentGateway;
import com.example.aimiddle.rag.EmbeddingProvider;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/v1")
public class HealthController {

    private final AgentGateway agentGateway;
    private final EmbeddingProvider embeddingProvider;

    public HealthController(AgentGateway agentGateway, EmbeddingProvider embeddingProvider) {
        this.agentGateway = agentGateway;
        this.embeddingProvider = embeddingProvider;
    }

    @GetMapping("/health")
    public ApiResponse<Map<String, Object>> health() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("status", "UP");
        data.put("provider", agentGateway.provider());
        data.put("model", agentGateway.model());
        data.put("embeddingProvider", embeddingProvider.name());
        data.put("time", LocalDateTime.now());
        return ApiResponse.ok(data);
    }
}
