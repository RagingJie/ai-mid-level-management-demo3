package com.example.aimiddle.gateway;

/**
 * 一次模型调用的 Token 用量统计，三个字段与 OpenAI 兼容协议 usage 中的字段对应。
 *
 * @param promptTokens 输入（提示词）消耗的 Token 数
 * @param completionTokens 模型生成内容消耗的 Token 数
 * @param totalTokens 本次调用消耗的 Token 总数
 */
public record TokenUsage(
        /** 输入提示词消耗的 Token 数，对应协议中的 prompt_tokens。 */
        int promptTokens,
        /** 模型输出内容消耗的 Token 数，对应协议中的 completion_tokens。 */
        int completionTokens,
        /** 输入与输出合计的 Token 总数，对应协议中的 total_tokens。 */
        int totalTokens) {

    /**
     * 返回零用量，供 mock 底座等无需真实统计的场景使用。
     *
     * @return 三项均为 0 的 TokenUsage
     */
    public static TokenUsage zero() {
        return new TokenUsage(0, 0, 0);
    }
}
