package com.example.aimiddle.common;

import com.example.aimiddle.gateway.AgentGateway;
import com.example.aimiddle.rag.EmbeddingProvider;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 健康检查控制器。
 *
 * <p>提供 {@code GET /api/v1/health}，用于确认应用已启动，并返回当前生效的
 * AI 底座、模型、向量化提供方名称和服务器时间。接口只读取组件元信息，
 * 不发起模型对话或向量化调用。</p>
 */
@RestController
@RequestMapping("/api/v1")
public class HealthController {

    /** AI Agent 网关，用于读取当前生效的底座名称和模型名称。 */
    private final AgentGateway agentGateway;
    /** 文本向量化提供方，用于读取当前生效的向量化实现名称。 */
    private final EmbeddingProvider embeddingProvider;

    /**
     * 注入健康检查所需的组件。
     *
     * @param agentGateway AI Agent 网关
     * @param embeddingProvider 文本向量化提供方
     */
    public HealthController(AgentGateway agentGateway, EmbeddingProvider embeddingProvider) {
        this.agentGateway = agentGateway;
        this.embeddingProvider = embeddingProvider;
    }

    /**
     * 返回应用健康状态与当前 AI 配置概览。
     *
     * @return 统一成功响应；data 依次包含 status（固定为 "UP"）、provider、model、
     *         embeddingProvider 和 time 五个字段
     */
    @GetMapping("/health")
    public ApiResponse<Map<String, Object>> health() {
        // 使用 LinkedHashMap 保持各字段在响应 JSON 中的插入顺序
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("status", "UP");
        data.put("provider", agentGateway.provider());
        data.put("model", agentGateway.model());
        data.put("embeddingProvider", embeddingProvider.name());
        data.put("time", LocalDateTime.now());
        return ApiResponse.ok(data);
    }
}
