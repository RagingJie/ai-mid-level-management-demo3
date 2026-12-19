package com.example.aimiddle.chat;

import com.example.aimiddle.common.ApiResponse;
import com.example.aimiddle.gateway.AgentReply;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 对话接口的 REST 控制器，对外暴露 POST /api/v1/agent/chat。
 * 只负责接收请求体、触发 Bean Validation 参数校验并包装统一响应；
 * 敏感词拦截、调用 AI 底座、输出净化与写调用日志都在 {@link AgentChatService} 中完成。
 */
@RestController
@RequestMapping("/api/v1/agent")
public class ChatController {

    /** 对话业务服务：承载全部对话业务逻辑。 */
    private final AgentChatService agentChatService;

    /**
     * 构造器：由 Spring 注入对话业务服务。
     *
     * @param agentChatService 对话业务服务
     */
    public ChatController(AgentChatService agentChatService) {
        this.agentChatService = agentChatService;
    }

    /**
     * 处理对话请求。
     *
     * @param request 请求体；{@code @Valid} 会先触发校验注解（消息条数、角色、内容长度、temperature 与 maxTokens 范围等）
     * @return 统一响应结构，{@code data} 为净化后的模型回复 {@link AgentReply}；请求参数非法或命中敏感词时抛出异常，由全局异常处理器转为错误响应
     */
    @PostMapping("/chat")
    public ApiResponse<AgentReply> chat(@Valid @RequestBody ChatRequest request) {
        // 业务处理和脱敏都在 AgentChatService 中完成，这里只负责包装成统一的 ApiResponse
        return ApiResponse.ok(agentChatService.chat(request));
    }
}
