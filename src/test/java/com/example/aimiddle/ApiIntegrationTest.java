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

/**
 * 主业务 API 的集成测试：启动完整的 Spring 应用上下文，通过 MockMvc 模拟 HTTP 请求，
 * 端到端验证健康检查、对话、学生档案脱敏、请求日志、RAG 文档上传/检索/问答/删除以及参数校验。
 *
 * <p>测试环境使用：</p>
 * <ul>
 *     <li>内存 H2 数据库（jdbc:h2:mem:aimiddle_it），每个用例执行前清空业务表；</li>
 *     <li>app.ai.provider=mock：AI 对话由 {@link MockAgentAdapter} 这个 Mock 实现替代真实大模型，
 *         返回固定回复 {@code MockAgentAdapter.MOCK_REPLY}，便于稳定断言；</li>
 *     <li>app.ai.embedding.provider=local：使用本地哈希向量化（local-hashing），不依赖外部服务；</li>
 *     <li>MockMvc：不启动真实端口，直接调用 Spring MVC 控制器并检查状态码、响应体和响应头。</li>
 * </ul>
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:aimiddle_it;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE",
        "app.ai.provider=mock",
        "app.ai.embedding.provider=local"
})
@AutoConfigureMockMvc
class ApiIntegrationTest {

    /** 模拟 HTTP 请求的测试工具，用来调用各个 API 并拿到响应。 */
    @Autowired
    private MockMvc mockMvc;

    /** 直接操作内存 H2 的 JdbcTemplate，在用例之间清理测试数据。 */
    @Autowired
    private JdbcTemplate jdbcTemplate;

    /** Jackson 的 JSON 工具，把响应体字符串解析成 JsonNode 方便断言。 */
    @Autowired
    private ObjectMapper objectMapper;

    /**
     * 每个用例执行前清空调用日志、文档分块和文档表，
     * 避免上一个用例留下的数据影响当前用例的查询、计数和分页断言。
     */
    @BeforeEach
    void cleanDatabase() {
        jdbcTemplate.update("DELETE FROM call_log");
        jdbcTemplate.update("DELETE FROM doc_chunks");
        jdbcTemplate.update("DELETE FROM documents");
    }

    /**
     * 场景：验证健康检查、Mock 对话以及对话后写入调用日志的完整链路。
     * 请求序列：GET /api/v1/health → POST /api/v1/agent/chat（带 system 和 user 两条消息）→
     * 按 chat 返回的 traceId 查询 GET /api/v1/logs。
     * 关键断言：健康检查返回 UP、provider=mock、model=mock-model、embeddingProvider=local-hashing；
     * 对话走 MockAgentAdapter，返回固定回复、finishReason=stop、totalTokens=0 且耗时非负；
     * 调用日志只有 1 条，场景为 CHAT、状态 SUCCESS、方法与路径正确，请求摘要包含“[user] 你好”，
     * 响应摘要为固定回复，未命中敏感词且 errorCode 为空；每个响应头 X-Trace-Id 都与响应体 traceId 一致。
     */
    @Test
    void healthAndChatUseConfiguredMockProviderAndWriteCallLog() throws Exception {
        // 健康检查响应：确认当前生效的 AI 与向量化实现配置
        MvcResult health = mockMvc.perform(get("/api/v1/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.status").value("UP"))
                .andExpect(jsonPath("$.data.provider").value("mock"))
                .andExpect(jsonPath("$.data.model").value("mock-model"))
                .andExpect(jsonPath("$.data.embeddingProvider").value("local-hashing"))
                .andReturn();
        assertTraceMatches(health);

        // 对话请求：系统提示词 + 用户问题，用来观察 Mock 提供方的返回
        MvcResult chat = postJson("/api/v1/agent/chat", """
                {"messages":[{"role":"system","content":"你是一个助手"},{"role":"user","content":"你好"}]}
                """);
        assertEquals(200, chat.getResponse().getStatus());
        // 解析对话响应体：data 中应包含 Mock 提供方信息、固定回复、结束原因、用量和耗时
        JsonNode chatBody = body(chat);
        assertEquals(0, chatBody.get("code").asInt());
        assertEquals("mock", chatBody.at("/data/provider").asText());
        assertEquals("mock-model", chatBody.at("/data/model").asText());
        assertEquals(MockAgentAdapter.MOCK_REPLY, chatBody.at("/data/content").asText());
        assertEquals("stop", chatBody.at("/data/finishReason").asText());
        assertEquals(0, chatBody.at("/data/usage/totalTokens").asInt());
        assertTrue(chatBody.at("/data/latencyMs").asLong() >= 0);
        assertTraceMatches(chat);

        // 用本次对话的 traceId 查询调用日志，确认只写入了这一条记录
        String traceId = chatBody.get("traceId").asText();
        // 按 traceId 过滤后的日志响应：total 为 1，items[0] 是本次 CHAT 调用
        JsonNode logs = body(mockMvc.perform(get("/api/v1/logs").param("traceId", traceId))
                .andExpect(status().isOk()).andReturn());
        assertEquals(1, logs.at("/data/total").asInt());
        // 本次对话对应的日志条目：校验场景、状态、请求信息、用量摘要和敏感词标记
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

    /**
     * 场景：验证学生档案查询的脱敏返回与调用日志脱敏，以及学生不存在时的失败日志。
     * 请求序列：GET /api/v1/students/S2025001/profile（成功）→ 按其 traceId 查询日志 →
     * GET /api/v1/students/S2025999/profile（不存在）→ 按其 traceId 查询日志。
     * 关键断言：成功时学号脱敏为 S2****01、姓名脱敏为张**，成绩/班级/标签正常返回且原始学号和姓名不出现在响应中；
     * 日志场景 STUDENT_PROFILE、SUCCESS，路径记录为脱敏模板 /api/v1/students/{studentId}/profile，provider 为空，
     * 请求与响应摘要都不包含原始学号/姓名；不存在时返回 404 与错误码 40401（消息“学生不存在”），
     * 对应日志为 FAILED、httpStatus=404、请求摘要中的学号脱敏为 S2****99、responseSummary 为空。
     */
    @Test
    void studentProfileIsMaskedAndLogged() throws Exception {
        // 成功查询档案：返回脱敏后的学号、姓名，其他字段保持原值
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
        // 原始响应字符串：确认整个响应体中都没有泄漏原始姓名与原始学号
        String raw = ok.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertFalse(raw.contains("张明远"));
        assertFalse(raw.contains("S2025001"));

        // 用成功响应的 traceId 查询日志，检查接口路径和摘要都做了脱敏
        String traceId = body(ok).get("traceId").asText();
        // 成功查询对应的日志：只有一条 STUDENT_PROFILE 记录
        JsonNode logs = body(mockMvc.perform(get("/api/v1/logs").param("traceId", traceId)).andReturn());
        // 该条学生档案日志：场景、状态、方法、模板化路径、provider 为空以及脱敏后的摘要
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

        // 查询不存在的学号：期望 404、业务码 40401 和固定提示
        MvcResult missing = mockMvc.perform(get("/api/v1/students/S2025999/profile"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(40401))
                .andExpect(jsonPath("$.message").value("学生不存在"))
                .andReturn();
        assertTraceMatches(missing);
        // 失败响应的 traceId 与对应日志条目：日志应标记 FAILED，并记录错误码和 HTTP 状态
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

    /**
     * 场景：验证对话输入命中敏感词时，在调用模型之前就被拦截，并写入 BLOCKED 日志。
     * 请求序列：POST /api/v1/agent/chat（用户消息含“代考”）→ 按响应 traceId 查询日志。
     * 关键断言：HTTP 422、业务码 42201、message 为“输入内容包含敏感词，请修改后重试”、data 为 null；
     * 日志恰好 1 条，场景 CHAT、状态 BLOCKED、errorCode=42201、httpStatus=422、sensitiveHit=true，
     * 没有响应摘要，请求摘要中敏感词被替换为 *** 而不出现“代考”原文。
     */
    @Test
    void sensitiveChatInputIsBlockedAndLoggedWithoutCallingModel() throws Exception {
        // 含敏感词的对话请求：应在调用 AI 底座之前被拦截
        MvcResult blocked = postJson("/api/v1/agent/chat",
                "{\"messages\":[{\"role\":\"user\",\"content\":\"请问如何代考？\"}]}");
        assertEquals(422, blocked.getResponse().getStatus());
        // 拦截响应体：统一错误结构，data 为空，并携带 traceId
        JsonNode response = body(blocked);
        assertEquals(42201, response.get("code").asInt());
        assertEquals("输入内容包含敏感词，请修改后重试", response.get("message").asText());
        assertTrue(response.get("data").isNull());
        assertTraceMatches(blocked);

        // 按 traceId 查询日志，确认只产生一条被拦截的 CHAT 记录
        JsonNode items = body(mockMvc.perform(get("/api/v1/logs")
                .param("traceId", response.get("traceId").asText())).andReturn()).at("/data/items");
        assertEquals(1, items.size());
        // 被拦截的对话日志：状态为 BLOCKED，命中敏感词标记为 true，请求摘要已打码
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

    /**
     * 场景：验证 RAG 问答入口同样会拦截含敏感词的问题。
     * 请求序列：POST /api/v1/rag/ask（问题含“代考”）→ 按响应 traceId 查询日志。
     * 关键断言：HTTP 422、业务码 42201；日志恰好 1 条，场景为 RAG_ASK、状态 BLOCKED、sensitiveHit=true。
     */
    @Test
    void ragAskAlsoBlocksSensitiveQuestion() throws Exception {
        // 含敏感词的 RAG 提问：期望在检索和调用模型前被拦截
        MvcResult blocked = postJson("/api/v1/rag/ask", "{\"question\":\"请帮我代考\"}");
        assertEquals(422, blocked.getResponse().getStatus());
        // 拦截响应体：业务码 42201 和用于查日志的 traceId
        JsonNode response = body(blocked);
        assertEquals(42201, response.get("code").asInt());

        // 按 traceId 查询日志：只应有一条 RAG_ASK 的 BLOCKED 记录
        JsonNode items = body(mockMvc.perform(get("/api/v1/logs")
                .param("traceId", response.get("traceId").asText())).andReturn()).at("/data/items");
        assertEquals(1, items.size());
        assertEquals("RAG_ASK", items.get(0).get("scene").asText());
        assertEquals("BLOCKED", items.get(0).get("status").asText());
        assertTrue(items.get(0).get("sensitiveHit").asBoolean());
    }

    /**
     * 场景：验证对话接口的参数校验失败时统一返回 400 与业务码 40001。
     * 请求序列：依次 POST /api/v1/agent/chat，发送 messages 为空数组、role 为不支持的 tool、
     * 最后一条消息为 assistant 三种非法请求体。
     * 关键断言：三种情况均为 HTTP 400、code=40001；第一种的 traceId 与响应头一致，
     * role 非法的错误消息包含“role”，最后一条为 assistant 的错误消息包含“最后一条消息”。
     */
    @Test
    void chatValidationErrorsReturn400Envelope() throws Exception {
        // messages 为空数组：参数校验失败，返回 400 / 40001
        MvcResult emptyMessages = postJson("/api/v1/agent/chat", "{\"messages\":[]}");
        assertEquals(400, emptyMessages.getResponse().getStatus());
        assertEquals(40001, body(emptyMessages).get("code").asInt());
        assertTraceMatches(emptyMessages);

        // role 为不支持的 tool：同样返回 400 / 40001，错误消息指出 role 问题
        MvcResult badRole = postJson("/api/v1/agent/chat",
                "{\"messages\":[{\"role\":\"tool\",\"content\":\"hello\"}]}");
        assertEquals(400, badRole.getResponse().getStatus());
        assertEquals(40001, body(badRole).get("code").asInt());
        assertTrue(body(badRole).get("message").asText().contains("role"));

        // 最后一条消息是 assistant：不符合“最后一条必须是 user”的校验规则
        MvcResult lastAssistant = postJson("/api/v1/agent/chat", """
                {"messages":[{"role":"user","content":"你好"},{"role":"assistant","content":"你好"}]}
                """);
        assertEquals(400, lastAssistant.getResponse().getStatus());
        assertEquals(40001, body(lastAssistant).get("code").asInt());
        assertTrue(body(lastAssistant).get("message").asText().contains("最后一条消息"));
    }

    /**
     * 场景：走通 RAG 的先上传、再检索/问答、最后删除的完整流程。
     * 请求序列：上传文本 → 查询文档列表 → 检索 → 提问 → 按 traceId 查询问答日志 →
     * 删除文档 → 再查列表 → 再检索 → 再提问 → 重复删除。
     * 关键断言：上传返回 documentId、原文件名、1 个分块、UTF-8 字节数和非空创建时间，列表 total=1；
     * 检索命中该文档第 0 个分块、分数大于 0、内容包含“释放氧气”、topK 回显为 3；
     * 提问返回 mock 固定回复和 1 条引用（documentId 一致），日志为 RAG_ASK/SUCCESS，请求摘要含问题，响应摘要为固定回复，totalTokens=0；
     * 删除返回 deleted=true 且列表 total=0；删除后检索 results 为空，提问返回 200 且答案包含“知识库中暂无可检索的资料”、引用为空、用量为 0；
     * 重复删除同一文档返回 404 与业务码 40402。
     */
    @Test
    void ragUploadSearchAskAndDeleteFlow() throws Exception {
        // 待上传的生物短文：内容足够短，只会被切成 1 个分块
        String bio = "光合作用是绿色植物利用光能，把二氧化碳和水转化成有机物并释放氧气的过程。光合作用主要发生在叶绿体中。";
        // 上传响应：HTTP 200 且业务码为 0
        MvcResult upload = uploadText("光合作用.txt", bio);
        assertEquals(200, upload.getResponse().getStatus());
        // 上传响应体 data：包含新文档 ID、文件名、分块数、字节数和创建时间
        JsonNode up = body(upload);
        assertEquals(0, up.get("code").asInt());
        // 新文档的 ID，后续检索、引用、删除都要用到它
        String documentId = up.at("/data/documentId").asText();
        assertEquals("光合作用.txt", up.at("/data/filename").asText());
        assertEquals(1, up.at("/data/chunkCount").asInt());
        assertEquals((long) bio.getBytes(StandardCharsets.UTF_8).length, up.at("/data/sizeBytes").asLong());
        assertFalse(up.at("/data/createdAt").asText().isBlank());
        assertTraceMatches(upload);

        // 文档列表：应能查到刚上传的文档，total=1 且 ID 一致
        mockMvc.perform(get("/api/v1/rag/documents"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.items[0].documentId").value(documentId));

        // 向量检索请求：topK=3，但当前知识库只有 1 个分块
        MvcResult search = postJson("/api/v1/rag/search",
                "{\"query\":\"光合作用释放什么气体\",\"topK\":3}");
        assertEquals(200, search.getResponse().getStatus());
        // 检索响应体：命中 1 条，来自刚上传的文档第 0 个分块，分数为正且内容包含答案关键词
        JsonNode searchBody = body(search);
        assertEquals(1, searchBody.at("/data/results").size());
        assertEquals(documentId, searchBody.at("/data/results/0/documentId").asText());
        assertEquals("光合作用.txt", searchBody.at("/data/results/0/filename").asText());
        assertEquals(0, searchBody.at("/data/results/0/chunkIndex").asInt());
        assertTrue(searchBody.at("/data/results/0/score").asDouble() > 0.0);
        assertTrue(searchBody.at("/data/results/0/content").asText().contains("释放氧气"));
        assertEquals(3, searchBody.at("/data/topK").asInt());

        // RAG 问答请求：应基于检索到的分块调用 Mock 提供方并返回引用
        MvcResult ask = postJson("/api/v1/rag/ask", "{\"question\":\"光合作用释放什么气体？\"}");
        assertEquals(200, ask.getResponse().getStatus());
        // 问答响应体 data：固定答案、provider/model、引用列表和耗时
        JsonNode askBody = body(ask);
        assertEquals(0, askBody.get("code").asInt());
        assertEquals("mock", askBody.at("/data/provider").asText());
        assertEquals("mock-model", askBody.at("/data/model").asText());
        assertEquals(MockAgentAdapter.MOCK_REPLY, askBody.at("/data/answer").asText());
        assertEquals(1, askBody.at("/data/citations").size());
        assertEquals(documentId, askBody.at("/data/citations/0/documentId").asText());
        assertTrue(askBody.at("/data/latencyMs").asLong() >= 0);
        assertTraceMatches(ask);

        // 按问答 traceId 查询日志：校验 RAG_ASK 成功日志中的请求/响应摘要与 token 数
        JsonNode items = body(mockMvc.perform(get("/api/v1/logs")
                .param("traceId", askBody.get("traceId").asText())).andReturn()).at("/data/items");
        assertEquals(1, items.size());
        assertEquals("RAG_ASK", items.get(0).get("scene").asText());
        assertEquals("SUCCESS", items.get(0).get("status").asText());
        assertTrue(items.get(0).get("requestSummary").asText().contains("光合作用释放什么气体"));
        assertEquals(MockAgentAdapter.MOCK_REPLY, items.get(0).get("responseSummary").asText());
        assertEquals(0, items.get(0).get("totalTokens").asInt());

        // 删除文档：返回被删除的 ID 和 deleted=true，随后列表应为空
        mockMvc.perform(delete("/api/v1/rag/documents/{id}", documentId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.documentId").value(documentId))
                .andExpect(jsonPath("$.data.deleted").value(true));
        assertEquals(0, body(mockMvc.perform(get("/api/v1/rag/documents")).andReturn()).at("/data/total").asInt());

        // 删除后再检索：知识库为空，因此 results 数量为 0
        JsonNode noResults = body(postJson("/api/v1/rag/search", "{\"query\":\"光合作用\"}"));
        assertEquals(0, noResults.at("/data/results").size());

        // 删除后再提问：接口仍返回 200，但走“无资料”的兜底回答，不产生引用和 token 消耗
        MvcResult emptyAsk = postJson("/api/v1/rag/ask", "{\"question\":\"光合作用释放什么气体？\"}");
        assertEquals(200, emptyAsk.getResponse().getStatus());
        // 空知识库时的问答响应体：兜底答案、零引用、零 token 用量
        JsonNode emptyAskBody = body(emptyAsk);
        assertTrue(emptyAskBody.at("/data/answer").asText().contains("知识库中暂无可检索的资料"));
        assertEquals(0, emptyAskBody.at("/data/citations").size());
        assertEquals(0, emptyAskBody.at("/data/usage/totalTokens").asInt());

        // 再次删除同一个文档：文档已不存在，返回 404 与业务码 40402
        mockMvc.perform(delete("/api/v1/rag/documents/{id}", documentId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(40402));
    }

    /**
     * 场景：验证向量检索的相关性排序，以及检索结果中的手机号、邮箱会被脱敏。
     * 请求序列：依次上传生物、物理、校园通知三个文档 → 用“牛顿第一定律的内容”检索 topK=1 →
     * 用“家长联系电话”检索 topK=3。
     * 关键断言：topK=1 时只返回 1 条且是物理笔记.md（相关文档排在第一位）；
     * 命中校园通知的结果序列化后包含 138****5678 和 t***@example.com，
     * 不包含原始手机号 13812345678 和原始邮箱 teacher@example.com。
     */
    @Test
    void ragRetrievalRanksRelevantDocumentFirstAndMasksResults() throws Exception {
        // 依次上传三份内容不同的资料，作为检索候选
        uploadText("生物笔记.txt",
                "光合作用是绿色植物利用光能，把二氧化碳和水转化成有机物并释放氧气的过程。");
        uploadText("物理笔记.md",
                "牛顿第一定律指出：一切物体在没有受到外力作用的时候，总保持静止状态或匀速直线运动状态。");
        uploadText("校园通知.txt", "校园通知：家长联系电话13812345678，邮箱teacher@example.com。");

        // 物理问题检索 topK=1：最相关的物理笔记应排在第一位且是唯一结果
        JsonNode ranked = body(postJson("/api/v1/rag/search",
                "{\"query\":\"牛顿第一定律的内容\",\"topK\":1}"));
        assertEquals(1, ranked.at("/data/results").size());
        assertEquals("物理笔记.md", ranked.at("/data/results/0/filename").asText());

        // 命中含手机号和邮箱的校园通知：结果内容中的敏感信息必须已脱敏
        JsonNode masked = body(postJson("/api/v1/rag/search",
                "{\"query\":\"家长联系电话\",\"topK\":3}"));
        // 把检索结果整体序列化后检查：只能出现脱敏形式，不能出现原始手机号/邮箱
        String serializedResults = masked.at("/data/results").toString();
        assertTrue(serializedResults.contains("138****5678"));
        assertFalse(serializedResults.contains("13812345678"));
        assertTrue(serializedResults.contains("t***@example.com"));
        assertFalse(serializedResults.contains("teacher@example.com"));
    }

    /**
     * 场景：验证 RAG 相关接口对非法输入返回的状态码和业务错误码。
     * 请求序列：上传 .pdf → 上传空内容 txt → 上传只含空白字符的 md →
     * 上传非法 UTF-8 字节的 txt → 空白 query 检索 → topK=11 检索。
     * 关键断言：不支持的扩展名返回 415 / 41501；空内容和纯空白内容均返回 400 / 40002；
     * 非法 UTF-8 返回 400 / 40001 且提示含“UTF-8”；空白 query 返回 400 / 40001；
     * topK 超过上限返回 400 / 40001 且提示含“topK”。
     */
    @Test
    void ragValidationErrorsReturnExpectedCodes() throws Exception {
        // 不支持的文件类型 .pdf：返回 415（不支持的媒体类型）与业务码 41501
        MvcResult pdf = uploadText("不支持.pdf", "hello");
        assertEquals(415, pdf.getResponse().getStatus());
        assertEquals(41501, body(pdf).get("code").asInt());

        // 内容为空的 txt：返回 400 与业务码 40002
        MvcResult empty = uploadText("empty.txt", "");
        assertEquals(400, empty.getResponse().getStatus());
        assertEquals(40002, body(empty).get("code").asInt());

        // 只含空格、换行、制表符的 md：去除空白后为空，同样返回 400 / 40002
        MvcResult blank = uploadText("blank.md", "  \n\t ");
        assertEquals(400, blank.getResponse().getStatus());
        assertEquals(40002, body(blank).get("code").asInt());

        // 手工构造非法 UTF-8 字节序列（0xC3 0x28）：解码失败应返回 400 / 40001
        MockMultipartFile badEncoding = new MockMultipartFile(
                "file", "bad.txt", "text/plain", new byte[]{(byte) 0xC3, 0x28});
        MvcResult badUtf8 = mockMvc.perform(multipart("/api/v1/rag/documents").file(badEncoding)).andReturn();
        assertEquals(400, badUtf8.getResponse().getStatus());
        assertEquals(40001, body(badUtf8).get("code").asInt());
        assertTrue(body(badUtf8).get("message").asText().contains("UTF-8"));

        // 检索 query 只有空白字符：参数校验失败，返回 400 / 40001
        MvcResult blankQuery = postJson("/api/v1/rag/search", "{\"query\":\"   \"}");
        assertEquals(400, blankQuery.getResponse().getStatus());
        assertEquals(40001, body(blankQuery).get("code").asInt());

        // 检索 topK=11 超出允许范围上限：返回 400 / 40001，并在消息中指明 topK
        MvcResult topKTooLarge = postJson("/api/v1/rag/search", "{\"query\":\"测试\",\"topK\":11}");
        assertEquals(400, topKTooLarge.getResponse().getStatus());
        assertEquals(40001, body(topKTooLarge).get("code").asInt());
        assertTrue(body(topKTooLarge).get("message").asText().contains("topK"));
    }

    /**
     * 场景：验证调用日志的默认排序、分页以及按场景、状态过滤。
     * 请求序列：先查询存在的学生档案（成功）→ 查询不存在的学生档案（失败）→ 成功对话一次，
     * 随后分别以默认参数、page=2&size=2、scene=STUDENT_PROFILE、status=FAILED 查询日志，
     * 最后用 size=0 和 size=101 验证分页参数越界。
     * 关键断言：共 3 条日志，默认 page=1、size=20，最新的 CHAT 排在第一页第一条；
     * 第二页 size=2 时 total 仍为 3、只有 1 条且 page=2；
     * scene 过滤得到 2 条学生档案日志，status=FAILED 过滤得到 1 条失败日志；
     * size=0 和 size=101 均返回 400 与业务码 40001。
     */
    @Test
    void logsCanBeFilteredAndPaginated() throws Exception {
        // 先制造三条不同类型/结果的调用日志：成功档案、失败档案、成功对话
        mockMvc.perform(get("/api/v1/students/S2025001/profile")).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/students/S2025999/profile")).andExpect(status().isNotFound());
        postJson("/api/v1/agent/chat", "{\"messages\":[{\"role\":\"user\",\"content\":\"你好\"}]}");

        // 默认查询全部日志：校验总数、条数、默认分页参数，以及最新的 CHAT 排在最前
        JsonNode all = body(mockMvc.perform(get("/api/v1/logs")).andExpect(status().isOk()).andReturn());
        assertEquals(3, all.at("/data/total").asInt());
        assertEquals(3, all.at("/data/items").size());
        assertEquals(1, all.at("/data/page").asInt());
        assertEquals(20, all.at("/data/size").asInt());
        assertEquals("CHAT", all.at("/data/items/0/scene").asText());

        // 分页查询第二页，每页 2 条：共 3 条时第二页只剩 1 条，page 回显为 2
        JsonNode pageTwo = body(mockMvc.perform(get("/api/v1/logs")
                .param("page", "2").param("size", "2")).andReturn());
        assertEquals(3, pageTwo.at("/data/total").asInt());
        assertEquals(1, pageTwo.at("/data/items").size());
        assertEquals(2, pageTwo.at("/data/page").asInt());

        // 按场景过滤 STUDENT_PROFILE：应只返回 2 条学生档案日志，且每条场景一致
        JsonNode studentLogs = body(mockMvc.perform(get("/api/v1/logs")
                .param("scene", "STUDENT_PROFILE")).andReturn());
        assertEquals(2, studentLogs.at("/data/total").asInt());
        studentLogs.at("/data/items").forEach(item ->
                assertEquals("STUDENT_PROFILE", item.get("scene").asText()));

        // 按状态过滤 FAILED：只有查询不存在学生的那 1 条失败日志
        JsonNode failedLogs = body(mockMvc.perform(get("/api/v1/logs")
                .param("status", "FAILED")).andReturn());
        assertEquals(1, failedLogs.at("/data/total").asInt());
        assertEquals("FAILED", failedLogs.at("/data/items/0").get("status").asText());

        // 分页参数边界：size=0 与 size=101 都越界，返回 400 / 40001
        mockMvc.perform(get("/api/v1/logs").param("size", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));
        mockMvc.perform(get("/api/v1/logs").param("size", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));
    }

    /**
     * 辅助方法：以 UTF-8 编码的 JSON 请求体发送 POST 请求，并返回未做断言的响应结果。
     *
     * @param uri  请求路径，例如 /api/v1/agent/chat
     * @param json JSON 请求体字符串
     * @return MockMvc 执行结果，包含状态码、响应头和响应体
     */
    private MvcResult postJson(String uri, String json) throws Exception {
        return mockMvc.perform(post(uri)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.getBytes(StandardCharsets.UTF_8))).andReturn();
    }

    /**
     * 辅助方法：把一段文本包装成名为 file 的 multipart 文本文件，上传到 RAG 文档接口。
     *
     * @param filename 上传文件名（扩展名会影响接口是否接受）
     * @param content  文件文本内容，按 UTF-8 编码成字节
     * @return MockMvc 执行结果（可能成功，也可能是校验失败的响应）
     */
    private MvcResult uploadText(String filename, String content) throws Exception {
        // 构造内存中的上传文件，字段名为 file，内容类型为 text/plain
        MockMultipartFile file = new MockMultipartFile(
                "file", filename, "text/plain", content.getBytes(StandardCharsets.UTF_8));
        return mockMvc.perform(multipart("/api/v1/rag/documents").file(file)).andReturn();
    }

    /**
     * 辅助方法：把 MockMvc 响应体按 UTF-8 解析为 JSON 树，便于用 JsonNode 断言字段。
     *
     * @param result MockMvc 执行结果
     * @return 响应体对应的 JsonNode
     */
    private JsonNode body(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    /**
     * 辅助方法：验证响应头 X-Trace-Id 存在且非空，并且与响应体中的 traceId 完全相同，
     * 确保可以用日志接口按同一个 traceId 串联排查。
     *
     * @param result MockMvc 执行结果
     */
    private void assertTraceMatches(MvcResult result) throws Exception {
        // 响应头中的链路追踪 ID，用于和响应体 traceId 比对
        String header = result.getResponse().getHeader("X-Trace-Id");
        assertNotNull(header);
        assertFalse(header.isBlank());
        assertEquals(header, body(result).get("traceId").asText());
    }
}
