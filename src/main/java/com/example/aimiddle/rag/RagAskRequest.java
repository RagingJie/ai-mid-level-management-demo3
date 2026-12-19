package com.example.aimiddle.rag;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * RAG 问答接口 {@code POST /api/v1/rag/ask} 的请求体。
 * 先在知识库中按问题检索相关资料，再把资料和问题一起交给模型生成有依据的回答。
 *
 * @param question 用户要询问的问题，不能为空白，最多 2000 个字符
 * @param topK 可选的检索片段数量；校验注解允许 1 到 50，不传时由检索配置取默认值，
 *             业务层还会按配置的最大值（默认 10）校验
 */
public record RagAskRequest(
        /** 用户的问题，服务层会先去除首尾空白并拦截敏感词，再用于检索和构造提示词。 */
        @NotBlank(message = "不能为空")
        @Size(max = 2000, message = "长度不能超过 2000 字符")
        String question,

        /** 可选的最多引用片段数；为空时使用 app.rag.default-top-k（默认 4）。 */
        @Min(value = 1, message = "必须在 1 到 50 之间")
        @Max(value = 50, message = "必须在 1 到 50 之间")
        Integer topK) {
}
