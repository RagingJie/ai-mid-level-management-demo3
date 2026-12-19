package com.example.aimiddle.rag;

/**
 * 检索服务内部使用的一条已打分候选切片，保留原始余弦分数和未净化的正文。
 * 检索完成后会通过 {@code RagRetrievalService.toSearchResult} 转换成对外响应对象，
 * 转换时对分数舍入、对正文进行脱敏和敏感词替换，并用于提示词之前也会先净化正文。
 *
 * @param documentId 切片所属文档的唯一标识
 * @param filename 所属文档的文件名，用于引用标注
 * @param chunkIndex 切片在文档内的顺序编号，从 0 开始
 * @param score 未舍入的余弦相似度分数，仅用于排序和后续格式化
 * @param content 切片原始正文，尚未做出口净化
 */
public record RetrievedChunk(
        /** 切片所属文档的标识，用于生成引用结果和同分排序。 */
        String documentId,
        /** 所属文档的文件名，用于标明资料出处。 */
        String filename,
        /** 切片在文档内的顺序编号，从 0 开始。 */
        int chunkIndex,
        /** 原始余弦相似度分数，未舍入；排序后转换为对外结果时才保留四位小数。 */
        double score,
        /** 数据库保存的切片原始正文，需净化后才返回给调用方或拼入模型提示词。 */
        String content) {
}
