package com.example.aimiddle.gateway;

import com.example.aimiddle.config.AiProperties;
import com.fasterxml.jackson.databind.ObjectMapper;

public class QwenAgentAdapter extends OpenAiCompatibleAgentAdapter {

    public QwenAgentAdapter(AiProperties properties, ObjectMapper objectMapper) {
        super("qwen", properties.getQwen(), properties, objectMapper);
    }
}
