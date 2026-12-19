package com.example.aimiddle.gateway;

import java.util.List;

/**
 * 一次对话请求，是业务层传给 {@link AgentGateway} 的统一入参。
 *
 * @param messages 对话消息列表，按上下文顺序排列，每条消息的角色只能是 system、user 或 assistant
 * @param temperature 采样温度，可为 null，为 null 时由适配器使用配置中的默认温度
 * @param maxTokens 最大输出 Token 数，可为 null，为 null 时由适配器使用配置中的默认值
 */
public record AgentRequest(
        /** 按上下文顺序排列的对话消息，包含 system 指令、用户输入与历史 assistant 回复。 */
        List<ChatMessage> messages,
        /** 采样温度（值越高输出越发散）；为 null 时使用 app.ai.default-temperature。 */
        Double temperature,
        /** 单次回复允许生成的最大 Token 数；为 null 时使用 app.ai.default-max-tokens。 */
        Integer maxTokens) {
}
