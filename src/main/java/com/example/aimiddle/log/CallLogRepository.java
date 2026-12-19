package com.example.aimiddle.log;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/**
 * 调用日志的数据访问层，使用 Spring JdbcTemplate 直接读写 call_log 表。
 * 只负责 SQL 执行与结果集映射，不负责脱敏、截断（这些由 CallLogService 在写入前完成）。
 * 动态过滤条件只拼接固定的 SQL 片段，过滤值一律通过 {@code ?} 占位符绑定，避免 SQL 注入。
 */
@Repository
public class CallLogRepository {

    /** SELECT 查询使用的列清单（文本块），与 ROW_MAPPER 读取的列一一对应；INSERT 时自增列 id 不写入，由数据库生成。 */
    private static final String COLUMNS = """
            id, trace_id, scene, method, path, provider, model, status, http_status, latency_ms,
            prompt_tokens, completion_tokens, total_tokens, request_summary, response_summary,
            sensitive_hit, error_code, error_message, created_at
            """;

    /** 行映射器：把 call_log 的一行 ResultSet 转成 CallLog record；可空的整型/长整型列通过 nullableInt、nullableLong 读取。 */
    private static final RowMapper<CallLog> ROW_MAPPER = (rs, rowNum) -> new CallLog(
            rs.getLong("id"),
            rs.getString("trace_id"),
            rs.getString("scene"),
            rs.getString("method"),
            rs.getString("path"),
            rs.getString("provider"),
            rs.getString("model"),
            rs.getString("status"),
            nullableInt(rs, "http_status"),
            nullableLong(rs, "latency_ms"),
            nullableInt(rs, "prompt_tokens"),
            nullableInt(rs, "completion_tokens"),
            nullableInt(rs, "total_tokens"),
            rs.getString("request_summary"),
            rs.getString("response_summary"),
            rs.getBoolean("sensitive_hit"),
            nullableInt(rs, "error_code"),
            rs.getString("error_message"),
            rs.getTimestamp("created_at").toLocalDateTime());

    /** Spring JDBC 操作模板：由构造器注入，负责执行 SQL、绑定参数并把结果集交给行映射器。 */
    private final JdbcTemplate jdbcTemplate;

    /**
     * 构造器：由 Spring 注入 JdbcTemplate。
     *
     * @param jdbcTemplate Spring JDBC 操作模板
     */
    public CallLogRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * 插入一条调用日志。不写入自增主键 id（由数据库生成），其余 18 个字段按固定顺序通过占位符绑定。
     *
     * @param log 待写入的日志记录（摘要、错误信息等应已由 CallLogService 完成脱敏并截断）
     */
    public void insert(CallLog log) {
        // 使用 ? 占位符参数化写入，列顺序与后面传入的 log 字段顺序一一对应
        jdbcTemplate.update("""
                        INSERT INTO call_log
                            (trace_id, scene, method, path, provider, model, status, http_status, latency_ms,
                             prompt_tokens, completion_tokens, total_tokens, request_summary, response_summary,
                             sensitive_hit, error_code, error_message, created_at)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """,
                log.traceId(), log.scene(), log.method(), log.path(), log.provider(), log.model(),
                log.status(), log.httpStatus(), log.latencyMs(), log.promptTokens(), log.completionTokens(),
                log.totalTokens(), log.requestSummary(), log.responseSummary(), log.sensitiveHit(),
                log.errorCode(), log.errorMessage(), log.createdAt());
    }

    /**
     * 统计满足过滤条件的调用日志总条数。
     *
     * @param scene   场景过滤值（已规范化）；null 表示不按场景过滤
     * @param status  状态过滤值（已规范化）；null 表示不按状态过滤
     * @param traceId 链路 ID 过滤值（已规范化）；null 表示不按链路 ID 过滤
     * @return 满足条件的日志总条数；查询结果为 null 时兜底返回 0
     */
    public long count(String scene, String status, String traceId) {
        // 按 WHERE 子句中占位符出现的顺序收集绑定的参数值
        List<Object> args = new ArrayList<>();
        // 动态拼出 WHERE 子句（只含固定 SQL 片段），过滤值被加入 args
        String where = buildWhere(scene, status, traceId, args);
        // COUNT(*) 的查询结果；理论上非空，这里对 null 做兜底
        Long total = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM call_log" + where, Long.class, args.toArray());
        return total == null ? 0L : total;
    }

    /**
     * 分页查询调用日志，按 id 倒序返回（最新的在前）。
     *
     * @param page    页码，从 1 开始（调用方已校验不小于 1）
     * @param size    每页条数（调用方已校验在 1~100 之间）
     * @param scene   场景过滤值（已规范化）；null 表示不过滤
     * @param status  状态过滤值（已规范化）；null 表示不过滤
     * @param traceId 链路 ID 过滤值（已规范化）；null 表示不过滤
     * @return 当前页的日志列表；没有符合条件的记录时返回空列表
     */
    public List<CallLog> findPage(int page, int size, String scene, String status, String traceId) {
        // 按 WHERE 子句中占位符出现的顺序收集参数，后面还会追加 LIMIT 与 OFFSET 的参数
        List<Object> args = new ArrayList<>();
        // 动态拼出 WHERE 子句（只含固定 SQL 片段），过滤值被加入 args
        String where = buildWhere(scene, status, traceId, args);
        // 先绑定 LIMIT 的每页条数
        args.add(size);
        // 计算跳过的行数：先转 long 再相乘，避免 (page - 1) * size 在 int 下溢出
        long offset = (long) (page - 1) * size;
        // 再绑定 OFFSET 的偏移量
        args.add(offset);
        return jdbcTemplate.query(
                "SELECT " + COLUMNS + " FROM call_log" + where + " ORDER BY id DESC LIMIT ? OFFSET ?",
                ROW_MAPPER, args.toArray());
    }

    /**
     * 根据非空的过滤条件动态拼接 WHERE 子句，并把对应的过滤值按顺序加入 args。
     * 过滤值全部通过 {@code ?} 占位符绑定，不会直接拼进 SQL；以恒真条件 WHERE 1 = 1 开头，便于统一追加 AND 条件。
     *
     * @param scene   场景过滤值；null 表示不追加该条件
     * @param status  状态过滤值；null 表示不追加该条件
     * @param traceId 链路 ID 过滤值；null 表示不追加该条件
     * @param args    输出参数：收集 WHERE 子句占位符对应的参数值
     * @return 以 " WHERE 1 = 1" 开头的 SQL 片段；没有任何过滤条件时该片段仍然合法
     */
    private String buildWhere(String scene, String status, String traceId, List<Object> args) {
        // 以恒真条件打头，后续每个可选过滤条件只需追加 " AND 列 = ?"
        StringBuilder where = new StringBuilder(" WHERE 1 = 1");
        if (scene != null) {
            where.append(" AND scene = ?");
            args.add(scene);
        }
        if (status != null) {
            where.append(" AND status = ?");
            args.add(status);
        }
        if (traceId != null) {
            where.append(" AND trace_id = ?");
            args.add(traceId);
        }
        return where.toString();
    }

    /**
     * 读取可能为 SQL NULL 的整型列。
     * 先用 getObject 区分 NULL 与数字 0，避免 getInt 把 NULL 静默读成 0。
     *
     * @param rs     当前结果集行
     * @param column 列名
     * @return 列值；列为 NULL 时返回 null
     * @throws SQLException 读取列失败时由 JDBC 抛出
     */
    private static Integer nullableInt(ResultSet rs, String column) throws SQLException {
        // 先按对象读取，SQL NULL 会得到 null，再安全地转为 Integer
        Object value = rs.getObject(column);
        return value == null ? null : ((Number) value).intValue();
    }

    /**
     * 读取可能为 SQL NULL 的长整型列。
     * 先用 getObject 区分 NULL 与数字 0，避免 getLong 把 NULL 静默读成 0。
     *
     * @param rs     当前结果集行
     * @param column 列名
     * @return 列值；列为 NULL 时返回 null
     * @throws SQLException 读取列失败时由 JDBC 抛出
     */
    private static Long nullableLong(ResultSet rs, String column) throws SQLException {
        // 先按对象读取，SQL NULL 会得到 null，再安全地转为 Long
        Object value = rs.getObject(column);
        return value == null ? null : ((Number) value).longValue();
    }
}
