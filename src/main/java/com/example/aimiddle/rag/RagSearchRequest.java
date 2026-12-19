package com.example.aimiddle.rag;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * RAG 检索接口 {@code POST /api/v1/rag/search} 的请求体。
 * 只做向量相似度检索并返回命中片段，不调用问答模型生成答案。
 *
 * @param query 用于检索的查询文本，不能为空白，最多 2000 个字符
 * @param topK 可选的返回片段数量；校验注解允许 1 到 50，不传时由检索配置取默认值，
 *             业务层还会按配置的最大值（默认 10）校验
 */
public record RagSearchRequest(
        /** 查询文本，服务层会去除首尾空白；文本会被向量化并与库中切片向量比较相似度。 */
        @NotBlank(message = "不能为空")
        @Size(max = 2000, message = "长度不能超过 2000 字符")
        String query,

        /** 可选的最多返回片段数；为空时使用 app.rag.default-top-k（默认 4）。 */
        @Min(value = 1, message = "必须在 1 到 50 之间")
        @Max(value = 50, message = "必须在 1 到 50 之间")
        Integer topK) {
}
