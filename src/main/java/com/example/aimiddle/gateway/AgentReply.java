package com.example.aimiddle.gateway;

/**
 * 一次 Agent 调用的统一回复，用于屏蔽各底座响应结构与字段命名的差异。
 *
 * @param provider 实际提供本次回答的底座标识
 * @param model 本次回答对应的模型名（适配器优先采用上游响应中返回的 model）
 * @param content 模型生成的回复正文
 * @param finishReason 结束原因，例如 stop 表示正常结束、length 表示输出因 max_tokens 被截断；上游未返回时为 null
 * @param usage 本次调用的 Token 用量统计
 * @param latencyMs 本次调用的耗时，单位毫秒
 */
public record AgentReply(
        /** 提供本次回答的底座标识，如 mock、deepseek、qwen。 */
        String provider,
        /** 本次回答对应的模型名，优先取上游响应中的 model，缺失时回退为配置的模型名。 */
        String model,
        /** 模型生成的回复正文。 */
        String content,
        /** 结束原因：stop 表示正常完成，length 表示输出因 max_tokens 被截断，上游未返回时为 null。 */
        String finishReason,
        /** 本次调用的 Token 用量；上游未提供 usage 时各项按 0 处理。 */
        TokenUsage usage,
        /** 本次调用的耗时，单位毫秒；mock 底座仅统计本地计时逻辑的耗时。 */
        long latencyMs) {
}
