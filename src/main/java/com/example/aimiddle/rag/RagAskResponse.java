package com.example.aimiddle.rag;

import com.example.aimiddle.gateway.TokenUsage;

import java.util.List;

/**
 * RAG 问答接口的响应体：包含最终回答、实际使用的模型信息和引用片段。
 * 正常回答由模型生成并经出口净化；知识库没有可检索资料时不调用模型，
 * 返回固定的空知识库提示文案，用量记为零，引用列表为空。
 *
 * @param answer 回答文本；模型回答会先脱敏和替换敏感词，空知识库时是固定提示文案
 * @param provider 模型提供方标识；正常回答取模型回复中的值，空知识库分支取网关配置值
 * @param model 模型名称；正常回答取模型回复中的值，空知识库分支取网关配置值
 * @param usage 本次模型调用的 Token 用量；未调用模型或模型未返回用量时为零用量
 * @param latencyMs 从问答处理开始到返回结果所经过的毫秒数
 * @param citations 检索到的引用片段，按相关度排序，已完成分数舍入和内容净化
 */
public record RagAskResponse(
        /** 最终回答文本；空知识库时是固定提示，不调用模型且用量为零。 */
        String answer,
        /** 实际回答所用模型的服务提供方标识，来自模型回复或网关报告。 */
        String provider,
        /** 实际回答所用的模型名称，便于前端展示与排查。 */
        String model,
        /** 提示词与回答消耗的 Token 统计；空知识库或缺失用量时全为零。 */
        TokenUsage usage,
        /** 本次问答的服务端耗时（毫秒），包含校验、检索、模型调用和出口净化等阶段。 */
        long latencyMs,
        /** 本次回答引用的检索片段列表；编号与提示词中的“[资料n]”相对应。 */
        List<RagSearchResult> citations) {
}
