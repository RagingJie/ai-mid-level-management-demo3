package com.example.aimiddle.rag;

/**
 * 面向调用方的检索命中结果，可被纯检索接口直接返回，也可作为问答响应的引用片段。
 * 与内部使用的 {@link RetrievedChunk} 不同，这里的内容已经过出口净化，分数保留四位小数。
 *
 * @param documentId 命中切片所属文档的唯一标识
 * @param filename 所属文档的文件名
 * @param chunkIndex 命中切片在文档内的顺序编号，从 0 开始
 * @param score 查询向量与切片向量的余弦相似度，按检索服务的规则四舍五入到四位小数
 * @param content 命中切片的正文，已脱敏并替换敏感词后返回
 */
public record RagSearchResult(
        /** 命中片段所属文档的标识，可用于追溯或定位来源文档。 */
        String documentId,
        /** 命中片段所属文档的文件名，便于用户识别引用出处。 */
        String filename,
        /** 命中片段在文档内的顺序编号，从 0 开始。 */
        int chunkIndex,
        /** 余弦相似度分数，数值越大越相关；返回前已舍入到四位小数。 */
        double score,
        /** 提供给调用方查看的片段正文，已做脱敏和敏感词替换。 */
        String content) {
}
