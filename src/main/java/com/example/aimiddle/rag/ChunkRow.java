package com.example.aimiddle.rag;

/**
 * 从数据库读取的一条文档切片，以及检索时需要的所属文档信息和已持久化的向量。
 * 相关表为 {@code doc_chunks}（切片）和 {@code documents}（文档）；本对象只在服务内部使用，
 * 不是直接返回给前端的响应，检索时会据此计算相似度并生成面向调用方的结果。
 *
 * @param documentId 切片所属文档的唯一标识
 * @param filename 所属文档的文件名，由联表查询得到，便于返回引用来源
 * @param chunkIndex 切片在所属文档内的顺序编号，从 0 开始
 * @param content 切片正文，检索命中后可作为问答参考资料
 * @param embeddingJson 入库时保存的向量 JSON，检索时需要反序列化为浮点数组
 */
public record ChunkRow(
        /** 切片所属文档的唯一标识，用于把命中片段追溯到原文档。 */
        String documentId,
        /** 所属文档的文件名，来自 documents 表，用于展示引用来源。 */
        String filename,
        /** 切片在文档内的顺序编号，从 0 开始，也用于同分结果的稳定排序。 */
        int chunkIndex,
        /** 切片的原始文本内容，是检索完成后交给调用方的正文依据。 */
        String content,
        /** 该切片向量经 Jackson 序列化后的 JSON 字符串，读取后再解析为 float 数组。 */
        String embeddingJson) {
}
