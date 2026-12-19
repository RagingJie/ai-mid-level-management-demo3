package com.example.aimiddle.rag;

import java.time.LocalDateTime;

/**
 * 已上传文档的元数据，不包含正文或向量。
 * 上传成功时作为结果返回，也用于文档列表接口；持久化到 {@code documents} 表的字段与组件一一对应。
 *
 * @param documentId 文档唯一标识，上传时由 UUID 生成
 * @param filename 清理后的文件名（仅保留名称，不含路径和控制字符）
 * @param sizeBytes 上传文件内容的字节数，按实际读取的字节数组长度统计
 * @param chunkCount 文本切片后的片段数量，也是该文档写入的向量条数
 * @param createdAt 文档入库时生成的本地日期时间
 */
public record DocumentInfo(
        /** 文档唯一标识，由上传服务生成，后续查询引用和删除都使用它。 */
        String documentId,
        /** 清理后的原始文件名，用于列表展示及检索结果、引用来源中的文件名。 */
        String filename,
        /** 上传内容的字节数；按解码前读取到的字节数组长度统计，包含可能存在的 BOM。 */
        long sizeBytes,
        /** 文本切片的数量；每片生成一个向量，因此也等于向量记录数。 */
        int chunkCount,
        /** 上传时的本地日期时间，列表按时间倒序展示时使用。 */
        LocalDateTime createdAt) {
}
