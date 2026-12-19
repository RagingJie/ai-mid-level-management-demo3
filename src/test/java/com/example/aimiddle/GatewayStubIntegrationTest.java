package com.example.aimiddle;

import com.example.aimiddle.common.ErrorCode;
import com.example.aimiddle.gateway.AgentGateway;
import com.example.aimiddle.gateway.AgentReply;
import com.example.aimiddle.gateway.AgentRequest;
import com.example.aimiddle.gateway.AiUpstreamException;
import com.example.aimiddle.gateway.TokenUsage;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:aimiddle_stub_it;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE",
        "app.ai.provider=mock",
        "app.ai.embedding.provider=local"
})
@AutoConfigureMockMvc
class GatewayStubIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @MockBean
    private AgentGateway agentGateway;

    @BeforeEach
    void setUp() {
        jdbcTemplate.update("DELETE FROM call_log");
        jdbcTemplate.update("DELETE FROM doc_chunks");
        jdbcTemplate.update("DELETE FROM documents");
        when(agentGateway.provider()).thenReturn("stub");
        when(agentGateway.model()).thenReturn("stub-model");
    }

    @Test
    void masksModelOutputBeforeReturningAndLogging() throws Exception {
        when(agentGateway.chat(any(AgentRequest.class))).thenReturn(new AgentReply(
                "stub", "stub-model",
                "请拨打 13812345678，邮箱 zhangsan@example.com，或咨询代考服务。",
                "stop", new TokenUsage(5, 6, 11), 12));

        MvcResult result = chat("你好");
        assertEquals(200, result.getResponse().getStatus());
        JsonNode response = body(result);
        assertEquals("请拨打 138****5678，邮箱 z***@example.com，或咨询***服务。",
                response.at("/data/content").asText());
        assertFalse(result.getResponse().getContentAsString(StandardCharsets.UTF_8).contains("13812345678"));

        JsonNode item = logs(response.get("traceId").asText()).at("/data/items/0");
        assertEquals("SUCCESS", item.get("status").asText());
        assertEquals(5, item.get("promptTokens").asInt());
        assertEquals(6, item.get("completionTokens").asInt());
        assertEquals(11, item.get("totalTokens").asInt());
        assertEquals("请拨打 138****5678，邮箱 z***@example.com，或咨询***服务。",
                item.get("responseSummary").asText());
        assertFalse(item.get("responseSummary").asText().contains("13812345678"));
        assertFalse(item.get("responseSummary").asText().contains("代考"));
    }

    @Test
    void upstreamFailureIsMappedAndLogged() throws Exception {
        when(agentGateway.chat(any(AgentRequest.class))).thenThrow(new AiUpstreamException(
                ErrorCode.AI_UPSTREAM_TIMEOUT,
                ErrorCode.AI_UPSTREAM_TIMEOUT.getDefaultMessage(),
                "stub timeout detail with phone 13812345678"));

        MvcResult result = chat("你好");
        assertEquals(504, result.getResponse().getStatus());
        JsonNode response = body(result);
        assertEquals(50401, response.get("code").asInt());
        assertEquals("AI 底座响应超时，请稍后重试", response.get("message").asText());
        assertTrue(response.get("data").isNull());

        JsonNode item = logs(response.get("traceId").asText()).at("/data/items/0");
        assertEquals("FAILED", item.get("status").asText());
        assertEquals(50401, item.get("errorCode").asInt());
        assertEquals(504, item.get("httpStatus").asInt());
        assertTrue(item.get("errorMessage").asText().contains("stub timeout detail"));
        assertTrue(item.get("errorMessage").asText().contains("138****5678"));
        assertFalse(item.get("errorMessage").asText().contains("13812345678"));
        assertTrue(item.get("responseSummary").isNull());
        assertFalse(item.get("sensitiveHit").asBoolean());
    }

    private MvcResult chat(String content) throws Exception {
        String json = "{\"messages\":[{\"role\":\"user\",\"content\":\"" + content + "\"}]}";
        return mockMvc.perform(post("/api/v1/agent/chat")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.getBytes(StandardCharsets.UTF_8))).andReturn();
    }

    private JsonNode logs(String traceId) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/logs").param("traceId", traceId)).andReturn();
        assertEquals(200, result.getResponse().getStatus());
        assertNotNull(result.getResponse().getHeader("X-Trace-Id"));
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private JsonNode body(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }
}
