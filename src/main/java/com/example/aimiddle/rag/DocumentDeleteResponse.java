package com.example.aimiddle.rag;

/**
 * 删除文档接口的响应体。
 * 删除成功时返回被删除的文档标识和 {@code deleted=true}；文档不存在或标识无效时，
 * 业务层会抛出异常，而不是返回 {@code deleted=false}。
 *
 * @param documentId 被删除文档的唯一标识
 * @param deleted 是否已成功删除文档；控制器收到的正常响应中为 {@code true}
 */
public record DocumentDeleteResponse(
        /** 被删除文档的唯一标识，便于前端确认删除的是哪一份资料。 */
        String documentId,
        /** 删除结果标记；正常返回时为 true，失败场景由异常响应表达。 */
        boolean deleted) {
}
