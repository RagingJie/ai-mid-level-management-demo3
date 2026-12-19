package com.example.aimiddle.chat;

import com.example.aimiddle.common.ApiResponse;
import com.example.aimiddle.gateway.AgentReply;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/agent")
public class ChatController {

    private final AgentChatService agentChatService;

    public ChatController(AgentChatService agentChatService) {
        this.agentChatService = agentChatService;
    }

    @PostMapping("/chat")
    public ApiResponse<AgentReply> chat(@Valid @RequestBody ChatRequest request) {
        return ApiResponse.ok(agentChatService.chat(request));
    }
}
