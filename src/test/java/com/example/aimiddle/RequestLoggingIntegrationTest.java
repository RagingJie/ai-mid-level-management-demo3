package com.example.aimiddle;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:aimiddle_logging_it;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE",
        "app.ai.provider=mock",
        "app.ai.embedding.provider=local"
})
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class RequestLoggingIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void cleanDatabase() {
        jdbcTemplate.update("DELETE FROM call_log");
        jdbcTemplate.update("DELETE FROM doc_chunks");
        jdbcTemplate.update("DELETE FROM documents");
    }

    @Test
    void everyRequestLogsAccessAndBusinessSummaryWithTraceId(CapturedOutput output) throws Exception {
        // 1) 成功的 GET 请求：开始/结束日志 + 业务日志；路径中的学号必须脱敏
        MvcResult profile = mockMvc.perform(get("/api/v1/students/S2025001/profile")).andReturn();
        assertEquals(200, profile.getResponse().getStatus());
        String profileTraceId = traceId(profile);
        String profileLogs = traceLines(output, profileTraceId);

        assertTrue(profileLogs.contains("[REQ ] 收到请求 GET /api/v1/students/S2****01/profile traceId=" + profileTraceId),
                profileLogs);
        assertTrue(profileLogs.contains("[RESP] 请求完成 GET /api/v1/students/S2****01/profile -> HTTP 200，耗时"),
                profileLogs);
        assertTrue(profileLogs.contains("[STUDENT_PROFILE] 查询成功 traceId=" + profileTraceId), profileLogs);
        assertTrue(profileLogs.contains("studentId=S2****01"), profileLogs);
        assertFalse(profileLogs.contains("S2025001"), "访问日志/业务日志中不应出现原始学号\n" + profileLogs);
        assertFalse(profileLogs.contains("张明远"), "控制台日志中不应出现原始姓名\n" + profileLogs);

        // 2) 被拦截的 POST 请求：同样有开始/结束日志，HTTP 422，且不打印敏感词原文
        String blockedJson = "{\"messages\":[{\"role\":\"user\",\"content\":\"请问如何代考？\"}]}";
        MvcResult blocked = mockMvc.perform(post("/api/v1/agent/chat")
                .contentType(MediaType.APPLICATION_JSON)
                .content(blockedJson.getBytes(StandardCharsets.UTF_8))).andReturn();
        assertEquals(422, blocked.getResponse().getStatus());
        String blockedTraceId = traceId(blocked);
        String blockedLogs = traceLines(output, blockedTraceId);

        assertTrue(blockedLogs.contains("[REQ ] 收到请求 POST /api/v1/agent/chat traceId=" + blockedTraceId), blockedLogs);
        assertTrue(blockedLogs.contains("-> HTTP 422，耗时"), blockedLogs);
        assertTrue(blockedLogs.contains("[CHAT] 输入命中敏感词，已在调用底座前拦截"), blockedLogs);
        assertFalse(blockedLogs.contains("代考"), "控制台日志中不应出现被拦截的敏感词原文\n" + blockedLogs);

        // 3) 成功的 POST 请求：业务摘要包含 provider/model/token，控制台里能看到对应 traceId
        String chatJson = "{\"messages\":[{\"role\":\"user\",\"content\":\"你好\"}]}";
        MvcResult chat = mockMvc.perform(post("/api/v1/agent/chat")
                .contentType(MediaType.APPLICATION_JSON)
                .content(chatJson.getBytes(StandardCharsets.UTF_8))).andReturn();
        assertEquals(200, chat.getResponse().getStatus());
        String chatTraceId = traceId(chat);
        String chatLogs = traceLines(output, chatTraceId);

        assertTrue(chatLogs.contains("[REQ ] 收到请求 POST /api/v1/agent/chat traceId=" + chatTraceId), chatLogs);
        assertTrue(chatLogs.contains("[CHAT] 对话成功 traceId=" + chatTraceId), chatLogs);
        assertTrue(chatLogs.contains("provider=mock"), chatLogs);
        assertTrue(chatLogs.contains("model=mock-model"), chatLogs);
        assertTrue(chatLogs.contains("totalTokens=0"), chatLogs);
        assertTrue(chatLogs.contains("-> HTTP 200，耗时"), chatLogs);
    }

    private String traceId(MvcResult result) throws Exception {
        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
        return body.get("traceId").asText();
    }

    private String traceLines(CapturedOutput output, String traceId) {
        List<String> lines = output.getOut().lines().filter(line -> line.contains(traceId)).toList();
        return String.join("\n", lines);
    }
}
