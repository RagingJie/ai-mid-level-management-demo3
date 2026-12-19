package com.example.aimiddle.log;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

@Repository
public class CallLogRepository {

    private static final String COLUMNS = """
            id, trace_id, scene, method, path, provider, model, status, http_status, latency_ms,
            prompt_tokens, completion_tokens, total_tokens, request_summary, response_summary,
            sensitive_hit, error_code, error_message, created_at
            """;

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

    private final JdbcTemplate jdbcTemplate;

    public CallLogRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void insert(CallLog log) {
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

    public long count(String scene, String status, String traceId) {
        List<Object> args = new ArrayList<>();
        String where = buildWhere(scene, status, traceId, args);
        Long total = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM call_log" + where, Long.class, args.toArray());
        return total == null ? 0L : total;
    }

    public List<CallLog> findPage(int page, int size, String scene, String status, String traceId) {
        List<Object> args = new ArrayList<>();
        String where = buildWhere(scene, status, traceId, args);
        args.add(size);
        long offset = (long) (page - 1) * size;
        args.add(offset);
        return jdbcTemplate.query(
                "SELECT " + COLUMNS + " FROM call_log" + where + " ORDER BY id DESC LIMIT ? OFFSET ?",
                ROW_MAPPER, args.toArray());
    }

    private String buildWhere(String scene, String status, String traceId, List<Object> args) {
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

    private static Integer nullableInt(ResultSet rs, String column) throws SQLException {
        Object value = rs.getObject(column);
        return value == null ? null : ((Number) value).intValue();
    }

    private static Long nullableLong(ResultSet rs, String column) throws SQLException {
        Object value = rs.getObject(column);
        return value == null ? null : ((Number) value).longValue();
    }
}
