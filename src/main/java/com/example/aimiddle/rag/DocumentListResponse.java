package com.example.aimiddle.rag;

import java.util.List;

/**
 * 文档列表接口的响应体：汇总总数，并携带按创建时间倒序排列的文档元数据。
 *
 * @param total 当前知识库中的文档总数，等于 {@code items.size()}
 * @param items 文档元数据列表，由仓储层按创建时间倒序（同时间再按 id 倒序）查出
 */
public record DocumentListResponse(
        /** 文档总数，直接取本次查询结果的数量；原型阶段未做分页。 */
        int total,
        /** 文档元数据列表，每个元素对应一份已上传的资料。 */
        List<DocumentInfo> items) {
}
