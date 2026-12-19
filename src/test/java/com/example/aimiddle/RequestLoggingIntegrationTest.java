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

/**
 * 请求日志集成测试：启动完整的 Spring 应用上下文，借助 {@link OutputCaptureExtension} 捕获控制台输出，
 * 验证每个 HTTP 请求都会打印带同一 traceId 的“收到请求 / 请求完成”访问日志和对应的业务摘要日志，
 * 并且控制台日志中的学号、姓名、敏感词和手机号等信息已按规则脱敏，不泄漏原文。
 *
 * <p>测试环境使用：</p>
 * <ul>
 *     <li>内存 H2 数据库（jdbc:h2:mem:aimiddle_logging_it），每个用例执行前清空业务表；</li>
 *     <li>app.ai.provider=mock：对话走 {@code MockAgentAdapter} 固定回复，便于稳定断言日志中的 provider/model/token；</li>
 *     <li>app.ai.embedding.provider=local：使用本地哈希向量化，不依赖外部服务；</li>
 *     <li>MockMvc：直接调用接口产生请求日志；{@link CapturedOutput} 提供本次测试期间的标准输出内容。</li>
 * </ul>
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:aimiddle_logging_it;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE",
        "app.ai.provider=mock",
        "app.ai.embedding.provider=local"
})
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class RequestLoggingIntegrationTest {

    /** 模拟 HTTP 请求的测试工具，用来触发档案查询和对话等接口。 */
    @Autowired
    private MockMvc mockMvc;

    /** Jackson 的 JSON 工具，用于从响应体中读取 traceId。 */
    @Autowired
    private ObjectMapper objectMapper;

    /** 直接操作内存 H2 的 JdbcTemplate，在每个用例前清理数据。 */
    @Autowired
    private JdbcTemplate jdbcTemplate;

    /**
     * 每个用例执行前清空调用日志、文档分块和文档表，
     * 避免上一个用例的数据影响接口行为和日志断言。
     */
    @BeforeEach
    void cleanDatabase() {
        jdbcTemplate.update("DELETE FROM call_log");
        jdbcTemplate.update("DELETE FROM doc_chunks");
        jdbcTemplate.update("DELETE FROM documents");
    }

    /**
     * 场景：验证三类请求都会输出带 traceId 的访问日志和业务日志，且日志内容已脱敏。
     * 请求序列：(1) 成功查询学生档案 GET /api/v1/students/S2025001/profile；
     * (2) 含敏感词的对话 POST /api/v1/agent/chat（被拦截，HTTP 422）；
     * (3) 正常对话 POST /api/v1/agent/chat（成功，HTTP 200）。每次请求后按响应 traceId 筛选控制台日志。
     * 关键断言：(1) 有 [REQ ] 收到请求、[RESP] 请求完成（路径中的学号脱敏为 S2****01，状态 200）和
     * [STUDENT_PROFILE] 查询成功日志，全程不出现原始学号 S2025001、原始姓名张明远；
     * (2) 同样有 [REQ ]/[RESP] 日志且状态为 HTTP 422，业务日志为“[CHAT] 输入命中敏感词，已在调用底座前拦截”，
     * 不出现敏感词“代考”原文；(3) 有 [REQ ] 收到请求、[CHAT] 对话成功日志（带同一 traceId），
     * 业务摘要包含 provider=mock、model=mock-model、totalTokens=0，访问日志为 HTTP 200 且有耗时。
     */
    @Test
    void everyRequestLogsAccessAndBusinessSummaryWithTraceId(CapturedOutput output) throws Exception {
        // 1) 成功的 GET 请求：开始/结束日志 + 业务日志；路径中的学号必须脱敏
        // 档案查询响应：HTTP 200，后续从响应体取 traceId 去筛选日志
        MvcResult profile = mockMvc.perform(get("/api/v1/students/S2025001/profile")).andReturn();
        assertEquals(200, profile.getResponse().getStatus());
        // 本次请求的 traceId：访问日志与业务日志都用它串联
        String profileTraceId = traceId(profile);
        // 控制台中所有包含该 traceId 的日志行（用换行拼接），供后续包含/不包含断言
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
        // 含敏感词的对话请求体：访问日志只能记录脱敏后的路径和状态，不能泄露原文
        String blockedJson = "{\"messages\":[{\"role\":\"user\",\"content\":\"请问如何代考？\"}]}";
        // 被拦截的对话响应：应返回 HTTP 422
        MvcResult blocked = mockMvc.perform(post("/api/v1/agent/chat")
                .contentType(MediaType.APPLICATION_JSON)
                .content(blockedJson.getBytes(StandardCharsets.UTF_8))).andReturn();
        assertEquals(422, blocked.getResponse().getStatus());
        // 被拦截请求的 traceId 和对应的控制台日志行
        String blockedTraceId = traceId(blocked);
        // 该 traceId 对应的访问日志与业务日志（应含拦截提示且不含敏感词原文）
        String blockedLogs = traceLines(output, blockedTraceId);

        assertTrue(blockedLogs.contains("[REQ ] 收到请求 POST /api/v1/agent/chat traceId=" + blockedTraceId), blockedLogs);
        assertTrue(blockedLogs.contains("-> HTTP 422，耗时"), blockedLogs);
        assertTrue(blockedLogs.contains("[CHAT] 输入命中敏感词，已在调用底座前拦截"), blockedLogs);
        assertFalse(blockedLogs.contains("代考"), "控制台日志中不应出现被拦截的敏感词原文\n" + blockedLogs);

        // 3) 成功的 POST 请求：业务摘要包含 provider/model/token，控制台里能看到对应 traceId
        // 正常对话请求体：用户只说了“你好”
        String chatJson = "{\"messages\":[{\"role\":\"user\",\"content\":\"你好\"}]}";
        // 成功对话响应：HTTP 200，业务摘要日志应带 provider/model/token 信息
        MvcResult chat = mockMvc.perform(post("/api/v1/agent/chat")
                .contentType(MediaType.APPLICATION_JSON)
                .content(chatJson.getBytes(StandardCharsets.UTF_8))).andReturn();
        assertEquals(200, chat.getResponse().getStatus());
        // 成功对话的 traceId 及控制台中对应的日志行
        String chatTraceId = traceId(chat);
        // 该 traceId 对应的访问日志和 [CHAT] 成功摘要日志
        String chatLogs = traceLines(output, chatTraceId);

        assertTrue(chatLogs.contains("[REQ ] 收到请求 POST /api/v1/agent/chat traceId=" + chatTraceId), chatLogs);
        assertTrue(chatLogs.contains("[CHAT] 对话成功 traceId=" + chatTraceId), chatLogs);
        assertTrue(chatLogs.contains("provider=mock"), chatLogs);
        assertTrue(chatLogs.contains("model=mock-model"), chatLogs);
        assertTrue(chatLogs.contains("totalTokens=0"), chatLogs);
        assertTrue(chatLogs.contains("-> HTTP 200，耗时"), chatLogs);
    }

    /**
     * 辅助方法：把响应体按 UTF-8 解析为 JSON，并取出统一响应结构中的 traceId 字段。
     *
     * @param result MockMvc 执行结果
     * @return 本次请求的 traceId
     */
    private String traceId(MvcResult result) throws Exception {
        // 解析出的响应体：统一响应结构中的 traceId 与日志里的 traceId 对应
        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
        return body.get("traceId").asText();
    }

    /**
     * 辅助方法：从已捕获的控制台输出中筛选出所有包含指定 traceId 的日志行，
     * 再用换行拼接成一个字符串，便于对“同一请求的日志”做包含/不包含断言。
     *
     * @param output  OutputCaptureExtension 捕获到的标准输出
     * @param traceId 要筛选的链路追踪 ID
     * @return 包含该 traceId 的日志行拼接结果；没有任何匹配时为空字符串
     */
    private String traceLines(CapturedOutput output, String traceId) {
        // 过滤出包含该 traceId 的日志行集合：只检查本次请求产生的日志，排除其他请求的干扰
        List<String> lines = output.getOut().lines().filter(line -> line.contains(traceId)).toList();
        return String.join("\n", lines);
    }
}
