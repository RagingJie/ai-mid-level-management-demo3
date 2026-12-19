package com.example.aimiddle.rag;

import java.util.List;

/**
 * RAG 检索接口的响应体：回显实际使用的查询文本和 topK，并返回按相关度降序排列的命中列表。
 *
 * @param query 去除首尾空白后的查询文本
 * @param topK 本次实际生效的最大返回条数；未传请求值时取配置默认值（默认 4）
 * @param results 命中结果列表，按余弦相似度降序排列；知识库切片不足 topK 时可能少于该值
 */
public record RagSearchResponse(
        /** 清理首尾空白后实际参与向量化的查询文本。 */
        String query,
        /** 实际生效的 topK 上限，便于调用方知道最多返回了多少条。 */
        int topK,
        /** 按相关度从高到低排列的命中片段，最多包含 topK 条。 */
        List<RagSearchResult> results) {
}
