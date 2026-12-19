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

/**
 * AI 网关桩（Stub）集成测试：启动完整的 Spring 应用上下文，用 Mockito 的 {@code @MockBean}
 * 把 {@link AgentGateway} 替换成可控的桩对象，模拟上游大模型的返回内容或异常，
 * 验证服务层在“返回给调用方”和“写入调用日志”两处都会对模型输出做脱敏，并把上游异常映射为统一错误响应。
 *
 * <p>测试环境使用：</p>
 * <ul>
 *     <li>内存 H2 数据库（jdbc:h2:mem:aimiddle_stub_it），每个用例执行前清空业务表；</li>
 *     <li>{@code @MockBean AgentGateway}：不调用真实模型网关，而是用 {@code when(...)} 指定
 *         provider=stub、model=stub-model，以及每个用例各自的 chat 返回或抛出的异常；</li>
 *     <li>配置中的 app.ai.provider=mock 与 app.ai.embedding.provider=local 仅用于满足应用装配，
 *         本类测试的对话分支由网关桩直接决定；</li>
 *     <li>MockMvc：直接调用 HTTP 接口，检查状态码、响应体以及按 traceId 查回的调用日志。</li>
 * </ul>
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:aimiddle_stub_it;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE",
        "app.ai.provider=mock",
        "app.ai.embedding.provider=local"
})
@AutoConfigureMockMvc
class GatewayStubIntegrationTest {

    /** 模拟 HTTP 请求的测试工具，用来调用对话与日志接口。 */
    @Autowired
    private MockMvc mockMvc;

    /** 直接操作内存 H2 的 JdbcTemplate，用于在每个用例前清理数据表。 */
    @Autowired
    private JdbcTemplate jdbcTemplate;

    /** Jackson 的 JSON 工具，把响应体解析成 JsonNode 方便断言。 */
    @Autowired
    private ObjectMapper objectMapper;

    /** 被 Mockito 替换的 AI 网关桩：每个用例可让它返回固定回复或抛出指定异常。 */
    @MockBean
    private AgentGateway agentGateway;

    /**
     * 每个用例执行前清空调用日志、文档分块和文档表，
     * 并给网关桩设置默认的 provider/model 标识，保证用例之间互不影响且日志字段稳定。
     */
    @BeforeEach
    void setUp() {
        jdbcTemplate.update("DELETE FROM call_log");
        jdbcTemplate.update("DELETE FROM doc_chunks");
        jdbcTemplate.update("DELETE FROM documents");
        when(agentGateway.provider()).thenReturn("stub");
        when(agentGateway.model()).thenReturn("stub-model");
    }

    /**
     * 场景：验证上游模型回复中夹带手机号、邮箱和敏感词时，接口返回值与日志摘要都先脱敏再输出。
     * 请求序列：让网关桩返回一段含 13812345678、zhangsan@example.com 和“代考服务”的固定回复 →
     * POST /api/v1/agent/chat（用户消息“你好”）→ 按响应 traceId 查询日志。
     * 关键断言：HTTP 200；data.content 中手机号变为 138****5678、邮箱变为 z***@example.com、“代考”变为 ***，
     * 且原始响应字符串不含原始手机号；日志状态 SUCCESS，保留桩返回的 promptTokens=5、completionTokens=6、
     * totalTokens=11，responseSummary 与脱敏后的回复一致，不含原始手机号和“代考”。
     */
    @Test
    void masksModelOutputBeforeReturningAndLogging() throws Exception {
        // 给网关桩编排返回值：一段故意包含手机号、邮箱和敏感词的模型回复，以及 token 用量和耗时
        when(agentGateway.chat(any(AgentRequest.class))).thenReturn(new AgentReply(
                "stub", "stub-model",
                "请拨打 13812345678，邮箱 zhangsan@example.com，或咨询代考服务。",
                "stop", new TokenUsage(5, 6, 11), 12));

        // 发起对话请求：接口返回前应先对模型输出脱敏
        MvcResult result = chat("你好");
        assertEquals(200, result.getResponse().getStatus());
        // 解析响应体 data.content：确认手机号、邮箱和敏感词都被替换成脱敏形式
        JsonNode response = body(result);
        assertEquals("请拨打 138****5678，邮箱 z***@example.com，或咨询***服务。",
                response.at("/data/content").asText());
        assertFalse(result.getResponse().getContentAsString(StandardCharsets.UTF_8).contains("13812345678"));

        // 按 traceId 查询本次调用的日志条目：日志里的响应摘要同样应是脱敏后的文本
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

    /**
     * 场景：验证上游网关抛出超时异常时，接口返回统一错误结构，并把失败详情脱敏后写入日志。
     * 请求序列：让网关桩的 chat 抛出携带 AI_UPSTREAM_TIMEOUT 错误码和含手机号详情的 AiUpstreamException →
     * POST /api/v1/agent/chat（用户消息“你好”）→ 按响应 traceId 查询日志。
     * 关键断言：HTTP 504、业务码 50401、message 为“AI 底座响应超时，请稍后重试”、data 为 null；
     * 日志状态 FAILED、errorCode=50401、httpStatus=504，errorMessage 保留“stub timeout detail”且手机号脱敏为 138****5678，
     * 不含原始手机号；responseSummary 为 null，sensitiveHit=false（这是上游异常，不是输入命中敏感词）。
     */
    @Test
    void upstreamFailureIsMappedAndLogged() throws Exception {
        // 给网关桩编排异常：超时错误码 + 默认提示 + 一段含原始手机号的上游详情
        when(agentGateway.chat(any(AgentRequest.class))).thenThrow(new AiUpstreamException(
                ErrorCode.AI_UPSTREAM_TIMEOUT,
                ErrorCode.AI_UPSTREAM_TIMEOUT.getDefaultMessage(),
                "stub timeout detail with phone 13812345678"));

        // 发起对话请求：上游异常应被全局异常处理映射为 504 的统一错误响应
        MvcResult result = chat("你好");
        assertEquals(504, result.getResponse().getStatus());
        // 解析错误响应体：校验业务码、提示文案，且 data 为空
        JsonNode response = body(result);
        assertEquals(50401, response.get("code").asInt());
        assertEquals("AI 底座响应超时，请稍后重试", response.get("message").asText());
        assertTrue(response.get("data").isNull());

        // 按 traceId 查询失败日志：校验错误码、HTTP 状态，以及 errorMessage 中手机号已脱敏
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

    /**
     * 辅助方法：拼一个只含一条 user 消息的对话请求体，POST 到 /api/v1/agent/chat 并返回响应结果。
     * 这里直接拼接 JSON 字符串，仅适用于内容中不含引号、反斜杠等需要转义字符的简单测试文本。
     *
     * @param content 用户消息内容
     * @return MockMvc 执行结果
     */
    private MvcResult chat(String content) throws Exception {
        // 构造对话请求的 JSON 字符串：messages 数组中只有一条 role=user 的消息
        String json = "{\"messages\":[{\"role\":\"user\",\"content\":\"" + content + "\"}]}";
        return mockMvc.perform(post("/api/v1/agent/chat")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.getBytes(StandardCharsets.UTF_8))).andReturn();
    }

    /**
     * 辅助方法：按 traceId 查询调用日志，并确认查询接口本身返回 200 且带 X-Trace-Id 响应头。
     *
     * @param traceId 要查询的链路追踪 ID
     * @return 日志接口响应的 JSON 树，其中 /data/items 为命中的日志列表
     */
    private JsonNode logs(String traceId) throws Exception {
        // 日志查询结果：状态码应为 200，响应头应带 X-Trace-Id
        MvcResult result = mockMvc.perform(get("/api/v1/logs").param("traceId", traceId)).andReturn();
        assertEquals(200, result.getResponse().getStatus());
        assertNotNull(result.getResponse().getHeader("X-Trace-Id"));
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    /**
     * 辅助方法：把 MockMvc 响应体按 UTF-8 解析为 JSON 树。
     *
     * @param result MockMvc 执行结果
     * @return 响应体对应的 JsonNode
     */
    private JsonNode body(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }
}
