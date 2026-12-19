package com.example.aimiddle.log;

import java.util.List;

/**
 * 调用日志分页查询结果，作为 GET /api/v1/logs 响应中的 {@code data}。
 *
 * @param page  当前页码（从 1 开始）
 * @param size  每页条数（1~100）
 * @param total 满足过滤条件的日志总条数（不受分页限制）
 * @param items 当前页的日志列表，按日志 id 倒序（最新在前）；无数据时为空列表
 */
public record CallLogPage(
        /** 当前页码（从 1 开始）。 */
        int page,
        /** 每页条数（1~100）。 */
        int size,
        /** 满足过滤条件的日志总条数，用于计算总页数和判断是否有下一页。 */
        long total,
        /** 当前页的调用日志列表，按 id 倒序；没有记录时为空列表。 */
        List<CallLog> items) {
}
