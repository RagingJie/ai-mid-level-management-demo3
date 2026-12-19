package com.example.aimiddle.gateway;

import com.example.aimiddle.config.AiProperties;
import com.fasterxml.jackson.databind.ObjectMapper;

public class DeepSeekAgentAdapter extends OpenAiCompatibleAgentAdapter {

    public DeepSeekAgentAdapter(AiProperties properties, ObjectMapper objectMapper) {
        super("deepseek", properties.getDeepseek(), properties, objectMapper);
    }
}
