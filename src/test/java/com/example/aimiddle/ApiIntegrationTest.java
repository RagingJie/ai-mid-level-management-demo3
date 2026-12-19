package com.example.aimiddle;

import com.example.aimiddle.gateway.MockAgentAdapter;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;

import static org.hamcrest.Matchers.hasItem;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:aimiddle_it;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE",
        "app.ai.provider=mock",
        "app.ai.embedding.provider=local"
})
@AutoConfigureMockMvc
class ApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @BeforeEach
    void cleanDatabase() {
        jdbcTemplate.update("DELETE FROM call_log");
        jdbcTemplate.update("DELETE FROM doc_chunks");
        jdbcTemplate.update("DELETE FROM documents");
    }

    @Test
    void healthAndChatUseConfiguredMockProviderAndWriteCallLog() throws Exception {
        MvcResult health = mockMvc.perform(get("/api/v1/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.status").value("UP"))
                .andExpect(jsonPath("$.data.provider").value("mock"))
                .andExpect(jsonPath("$.data.model").value("mock-model"))
                .andExpect(jsonPath("$.data.embeddingProvider").value("local-hashing"))
                .andReturn();
        assertTraceMatches(health);

        MvcResult chat = postJson("/api/v1/agent/chat", """
                {"messages":[{"role":"system","content":"你是一个助手"},{"role":"user","content":"你好"}]}
                """);
        assertEquals(200, chat.getResponse().getStatus());
        JsonNode chatBody = body(chat);
        assertEquals(0, chatBody.get("code").asInt());
        assertEquals("mock", chatBody.at("/data/provider").asText());
        assertEquals("mock-model", chatBody.at("/data/model").asText());
        assertEquals(MockAgentAdapter.MOCK_REPLY, chatBody.at("/data/content").asText());
        assertEquals("stop", chatBody.at("/data/finishReason").asText());
        assertEquals(0, chatBody.at("/data/usage/totalTokens").asInt());
        assertTrue(chatBody.at("/data/latencyMs").asLong() >= 0);
        assertTraceMatches(chat);

        String traceId = chatBody.get("traceId").asText();
        JsonNode logs = body(mockMvc.perform(get("/api/v1/logs").param("traceId", traceId))
                .andExpect(status().isOk()).andReturn());
        assertEquals(1, logs.at("/data/total").asInt());
        JsonNode item = logs.at("/data/items/0");
        assertEquals("CHAT", item.get("scene").asText());
        assertEquals("SUCCESS", item.get("status").asText());
        assertEquals("POST", item.get("method").asText());
        assertEquals("/api/v1/agent/chat", item.get("path").asText());
        assertEquals("mock", item.get("provider").asText());
        assertEquals("mock-model", item.get("model").asText());
        assertEquals(200, item.get("httpStatus").asInt());
        assertEquals(0, item.get("totalTokens").asInt());
        assertTrue(item.get("requestSummary").asText().contains("[user] 你好"));
        assertEquals(MockAgentAdapter.MOCK_REPLY, item.get("responseSummary").asText());
        assertFalse(item.get("sensitiveHit").asBoolean());
        assertTrue(item.get("errorCode").isNull());
        assertFalse(item.get("createdAt").asText().isBlank());
    }

    @Test
    void studentProfileIsMaskedAndLogged() throws Exception {
        MvcResult ok = mockMvc.perform(get("/api/v1/students/S2025001/profile"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.studentId").value("S2****01"))
                .andExpect(jsonPath("$.data.name").value("张**"))
                .andExpect(jsonPath("$.data.grade").value("初二"))
                .andExpect(jsonPath("$.data.className").value("3班"))
                .andExpect(jsonPath("$.data.tags", hasItem("数学基础薄弱")))
                .andReturn();
        assertTraceMatches(ok);
        String raw = ok.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertFalse(raw.contains("张明远"));
        assertFalse(raw.contains("S2025001"));

        String traceId = body(ok).get("traceId").asText();
        JsonNode logs = body(mockMvc.perform(get("/api/v1/logs").param("traceId", traceId)).andReturn());
        JsonNode item = logs.at("/data/items/0");
        assertEquals("STUDENT_PROFILE", item.get("scene").asText());
        assertEquals("SUCCESS", item.get("status").asText());
        assertEquals("GET", item.get("method").asText());
        assertEquals("/api/v1/students/{studentId}/profile", item.get("path").asText());
        assertTrue(item.get("provider").isNull());
        assertTrue(item.get("requestSummary").asText().contains("S2****01"));
        assertFalse(item.get("requestSummary").asText().contains("S2025001"));
        assertTrue(item.get("responseSummary").asText().contains("张**"));
        assertFalse(item.get("responseSummary").asText().contains("张明远"));

        MvcResult missing = mockMvc.perform(get("/api/v1/students/S2025999/profile"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(40401))
                .andExpect(jsonPath("$.message").value("学生不存在"))
                .andReturn();
        assertTraceMatches(missing);
        String missingTraceId = body(missing).get("traceId").asText();
        JsonNode failedItem = body(mockMvc.perform(get("/api/v1/logs").param("traceId", missingTraceId))
                .andReturn()).at("/data/items/0");
        assertEquals("FAILED", failedItem.get("status").asText());
        assertEquals(40401, failedItem.get("errorCode").asInt());
        assertEquals(404, failedItem.get("httpStatus").asInt());
        assertTrue(failedItem.get("requestSummary").asText().contains("S2****99"));
        assertFalse(failedItem.get("requestSummary").asText().contains("S2025999"));
        assertTrue(failedItem.get("responseSummary").isNull());
    }

    @Test
    void sensitiveChatInputIsBlockedAndLoggedWithoutCallingModel() throws Exception {
        MvcResult blocked = postJson("/api/v1/agent/chat",
                "{\"messages\":[{\"role\":\"user\",\"content\":\"请问如何代考？\"}]}");
        assertEquals(422, blocked.getResponse().getStatus());
        JsonNode response = body(blocked);
        assertEquals(42201, response.get("code").asInt());
        assertEquals("输入内容包含敏感词，请修改后重试", response.get("message").asText());
        assertTrue(response.get("data").isNull());
        assertTraceMatches(blocked);

        JsonNode items = body(mockMvc.perform(get("/api/v1/logs")
                .param("traceId", response.get("traceId").asText())).andReturn()).at("/data/items");
        assertEquals(1, items.size());
        JsonNode item = items.get(0);
        assertEquals("CHAT", item.get("scene").asText());
        assertEquals("BLOCKED", item.get("status").asText());
        assertEquals(42201, item.get("errorCode").asInt());
        assertEquals(422, item.get("httpStatus").asInt());
        assertTrue(item.get("sensitiveHit").asBoolean());
        assertTrue(item.get("responseSummary").isNull());
        assertFalse(item.get("requestSummary").asText().contains("代考"));
        assertTrue(item.get("requestSummary").asText().contains("***"));
    }

    @Test
    void ragAskAlsoBlocksSensitiveQuestion() throws Exception {
        MvcResult blocked = postJson("/api/v1/rag/ask", "{\"question\":\"请帮我代考\"}");
        assertEquals(422, blocked.getResponse().getStatus());
        JsonNode response = body(blocked);
        assertEquals(42201, response.get("code").asInt());

        JsonNode items = body(mockMvc.perform(get("/api/v1/logs")
                .param("traceId", response.get("traceId").asText())).andReturn()).at("/data/items");
        assertEquals(1, items.size());
        assertEquals("RAG_ASK", items.get(0).get("scene").asText());
        assertEquals("BLOCKED", items.get(0).get("status").asText());
        assertTrue(items.get(0).get("sensitiveHit").asBoolean());
    }

    @Test
    void chatValidationErrorsReturn400Envelope() throws Exception {
        MvcResult emptyMessages = postJson("/api/v1/agent/chat", "{\"messages\":[]}");
        assertEquals(400, emptyMessages.getResponse().getStatus());
        assertEquals(40001, body(emptyMessages).get("code").asInt());
        assertTraceMatches(emptyMessages);

        MvcResult badRole = postJson("/api/v1/agent/chat",
                "{\"messages\":[{\"role\":\"tool\",\"content\":\"hello\"}]}");
        assertEquals(400, badRole.getResponse().getStatus());
        assertEquals(40001, body(badRole).get("code").asInt());
        assertTrue(body(badRole).get("message").asText().contains("role"));

        MvcResult lastAssistant = postJson("/api/v1/agent/chat", """
                {"messages":[{"role":"user","content":"你好"},{"role":"assistant","content":"你好"}]}
                """);
        assertEquals(400, lastAssistant.getResponse().getStatus());
        assertEquals(40001, body(lastAssistant).get("code").asInt());
        assertTrue(body(lastAssistant).get("message").asText().contains("最后一条消息"));
    }

    @Test
    void ragUploadSearchAskAndDeleteFlow() throws Exception {
        String bio = "光合作用是绿色植物利用光能，把二氧化碳和水转化成有机物并释放氧气的过程。光合作用主要发生在叶绿体中。";
        MvcResult upload = uploadText("光合作用.txt", bio);
        assertEquals(200, upload.getResponse().getStatus());
        JsonNode up = body(upload);
        assertEquals(0, up.get("code").asInt());
        String documentId = up.at("/data/documentId").asText();
        assertEquals("光合作用.txt", up.at("/data/filename").asText());
        assertEquals(1, up.at("/data/chunkCount").asInt());
        assertEquals((long) bio.getBytes(StandardCharsets.UTF_8).length, up.at("/data/sizeBytes").asLong());
        assertFalse(up.at("/data/createdAt").asText().isBlank());
        assertTraceMatches(upload);

        mockMvc.perform(get("/api/v1/rag/documents"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.items[0].documentId").value(documentId));

        MvcResult search = postJson("/api/v1/rag/search",
                "{\"query\":\"光合作用释放什么气体\",\"topK\":3}");
        assertEquals(200, search.getResponse().getStatus());
        JsonNode searchBody = body(search);
        assertEquals(1, searchBody.at("/data/results").size());
        assertEquals(documentId, searchBody.at("/data/results/0/documentId").asText());
        assertEquals("光合作用.txt", searchBody.at("/data/results/0/filename").asText());
        assertEquals(0, searchBody.at("/data/results/0/chunkIndex").asInt());
        assertTrue(searchBody.at("/data/results/0/score").asDouble() > 0.0);
        assertTrue(searchBody.at("/data/results/0/content").asText().contains("释放氧气"));
        assertEquals(3, searchBody.at("/data/topK").asInt());

        MvcResult ask = postJson("/api/v1/rag/ask", "{\"question\":\"光合作用释放什么气体？\"}");
        assertEquals(200, ask.getResponse().getStatus());
        JsonNode askBody = body(ask);
        assertEquals(0, askBody.get("code").asInt());
        assertEquals("mock", askBody.at("/data/provider").asText());
        assertEquals("mock-model", askBody.at("/data/model").asText());
        assertEquals(MockAgentAdapter.MOCK_REPLY, askBody.at("/data/answer").asText());
        assertEquals(1, askBody.at("/data/citations").size());
        assertEquals(documentId, askBody.at("/data/citations/0/documentId").asText());
        assertTrue(askBody.at("/data/latencyMs").asLong() >= 0);
        assertTraceMatches(ask);

        JsonNode items = body(mockMvc.perform(get("/api/v1/logs")
                .param("traceId", askBody.get("traceId").asText())).andReturn()).at("/data/items");
        assertEquals(1, items.size());
        assertEquals("RAG_ASK", items.get(0).get("scene").asText());
        assertEquals("SUCCESS", items.get(0).get("status").asText());
        assertTrue(items.get(0).get("requestSummary").asText().contains("光合作用释放什么气体"));
        assertEquals(MockAgentAdapter.MOCK_REPLY, items.get(0).get("responseSummary").asText());
        assertEquals(0, items.get(0).get("totalTokens").asInt());

        mockMvc.perform(delete("/api/v1/rag/documents/{id}", documentId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.documentId").value(documentId))
                .andExpect(jsonPath("$.data.deleted").value(true));
        assertEquals(0, body(mockMvc.perform(get("/api/v1/rag/documents")).andReturn()).at("/data/total").asInt());

        JsonNode noResults = body(postJson("/api/v1/rag/search", "{\"query\":\"光合作用\"}"));
        assertEquals(0, noResults.at("/data/results").size());

        MvcResult emptyAsk = postJson("/api/v1/rag/ask", "{\"question\":\"光合作用释放什么气体？\"}");
        assertEquals(200, emptyAsk.getResponse().getStatus());
        JsonNode emptyAskBody = body(emptyAsk);
        assertTrue(emptyAskBody.at("/data/answer").asText().contains("知识库中暂无可检索的资料"));
        assertEquals(0, emptyAskBody.at("/data/citations").size());
        assertEquals(0, emptyAskBody.at("/data/usage/totalTokens").asInt());

        mockMvc.perform(delete("/api/v1/rag/documents/{id}", documentId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(40402));
    }

    @Test
    void ragRetrievalRanksRelevantDocumentFirstAndMasksResults() throws Exception {
        uploadText("生物笔记.txt",
                "光合作用是绿色植物利用光能，把二氧化碳和水转化成有机物并释放氧气的过程。");
        uploadText("物理笔记.md",
                "牛顿第一定律指出：一切物体在没有受到外力作用的时候，总保持静止状态或匀速直线运动状态。");
        uploadText("校园通知.txt", "校园通知：家长联系电话13812345678，邮箱teacher@example.com。");

        JsonNode ranked = body(postJson("/api/v1/rag/search",
                "{\"query\":\"牛顿第一定律的内容\",\"topK\":1}"));
        assertEquals(1, ranked.at("/data/results").size());
        assertEquals("物理笔记.md", ranked.at("/data/results/0/filename").asText());

        JsonNode masked = body(postJson("/api/v1/rag/search",
                "{\"query\":\"家长联系电话\",\"topK\":3}"));
        String serializedResults = masked.at("/data/results").toString();
        assertTrue(serializedResults.contains("138****5678"));
        assertFalse(serializedResults.contains("13812345678"));
        assertTrue(serializedResults.contains("t***@example.com"));
        assertFalse(serializedResults.contains("teacher@example.com"));
    }

    @Test
    void ragValidationErrorsReturnExpectedCodes() throws Exception {
        MvcResult pdf = uploadText("不支持.pdf", "hello");
        assertEquals(415, pdf.getResponse().getStatus());
        assertEquals(41501, body(pdf).get("code").asInt());

        MvcResult empty = uploadText("empty.txt", "");
        assertEquals(400, empty.getResponse().getStatus());
        assertEquals(40002, body(empty).get("code").asInt());

        MvcResult blank = uploadText("blank.md", "  \n\t ");
        assertEquals(400, blank.getResponse().getStatus());
        assertEquals(40002, body(blank).get("code").asInt());

        MockMultipartFile badEncoding = new MockMultipartFile(
                "file", "bad.txt", "text/plain", new byte[]{(byte) 0xC3, 0x28});
        MvcResult badUtf8 = mockMvc.perform(multipart("/api/v1/rag/documents").file(badEncoding)).andReturn();
        assertEquals(400, badUtf8.getResponse().getStatus());
        assertEquals(40001, body(badUtf8).get("code").asInt());
        assertTrue(body(badUtf8).get("message").asText().contains("UTF-8"));

        MvcResult blankQuery = postJson("/api/v1/rag/search", "{\"query\":\"   \"}");
        assertEquals(400, blankQuery.getResponse().getStatus());
        assertEquals(40001, body(blankQuery).get("code").asInt());

        MvcResult topKTooLarge = postJson("/api/v1/rag/search", "{\"query\":\"测试\",\"topK\":11}");
        assertEquals(400, topKTooLarge.getResponse().getStatus());
        assertEquals(40001, body(topKTooLarge).get("code").asInt());
        assertTrue(body(topKTooLarge).get("message").asText().contains("topK"));
    }

    @Test
    void logsCanBeFilteredAndPaginated() throws Exception {
        mockMvc.perform(get("/api/v1/students/S2025001/profile")).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/students/S2025999/profile")).andExpect(status().isNotFound());
        postJson("/api/v1/agent/chat", "{\"messages\":[{\"role\":\"user\",\"content\":\"你好\"}]}");

        JsonNode all = body(mockMvc.perform(get("/api/v1/logs")).andExpect(status().isOk()).andReturn());
        assertEquals(3, all.at("/data/total").asInt());
        assertEquals(3, all.at("/data/items").size());
        assertEquals(1, all.at("/data/page").asInt());
        assertEquals(20, all.at("/data/size").asInt());
        assertEquals("CHAT", all.at("/data/items/0/scene").asText());

        JsonNode pageTwo = body(mockMvc.perform(get("/api/v1/logs")
                .param("page", "2").param("size", "2")).andReturn());
        assertEquals(3, pageTwo.at("/data/total").asInt());
        assertEquals(1, pageTwo.at("/data/items").size());
        assertEquals(2, pageTwo.at("/data/page").asInt());

        JsonNode studentLogs = body(mockMvc.perform(get("/api/v1/logs")
                .param("scene", "STUDENT_PROFILE")).andReturn());
        assertEquals(2, studentLogs.at("/data/total").asInt());
        studentLogs.at("/data/items").forEach(item ->
                assertEquals("STUDENT_PROFILE", item.get("scene").asText()));

        JsonNode failedLogs = body(mockMvc.perform(get("/api/v1/logs")
                .param("status", "FAILED")).andReturn());
        assertEquals(1, failedLogs.at("/data/total").asInt());
        assertEquals("FAILED", failedLogs.at("/data/items/0").get("status").asText());

        mockMvc.perform(get("/api/v1/logs").param("size", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));
        mockMvc.perform(get("/api/v1/logs").param("size", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));
    }

    private MvcResult postJson(String uri, String json) throws Exception {
        return mockMvc.perform(post(uri)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.getBytes(StandardCharsets.UTF_8))).andReturn();
    }

    private MvcResult uploadText(String filename, String content) throws Exception {
        MockMultipartFile file = new MockMultipartFile(
                "file", filename, "text/plain", content.getBytes(StandardCharsets.UTF_8));
        return mockMvc.perform(multipart("/api/v1/rag/documents").file(file)).andReturn();
    }

    private JsonNode body(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private void assertTraceMatches(MvcResult result) throws Exception {
        String header = result.getResponse().getHeader("X-Trace-Id");
        assertNotNull(header);
        assertFalse(header.isBlank());
        assertEquals(header, body(result).get("traceId").asText());
    }
}
