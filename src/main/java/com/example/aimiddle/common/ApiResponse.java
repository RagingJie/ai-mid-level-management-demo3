package com.example.aimiddle.common;

/**
 * 统一 API 响应结构。
 *
 * @param code 业务状态码，0 表示成功；失败时为对应错误码
 * @param message 提示信息，成功时为 "OK"，失败时为错误说明
 * @param data 成功时返回的业务数据，失败时为 null
 * @param traceId 本次请求的链路追踪 ID，便于关联服务端日志
 * @param <T> 业务数据类型
 */
public record ApiResponse<T>(
        /** 业务状态码，0 表示成功；失败时对应 {@link ErrorCode} 中的业务码。 */
        int code,
        /** 提示信息，成功时固定为 "OK"，失败时为错误说明。 */
        String message,
        /** 成功时返回的业务数据，失败时固定为 null。 */
        T data,
        /** 本次请求的链路追踪 ID，取自 {@link TraceContext#getOrCreate()}，用于关联日志。 */
        String traceId) {

    /**
     * 构造成功响应。
     *
     * <p>业务状态码固定为 0，提示信息固定为 "OK"，并自动附带当前请求的 traceId。</p>
     *
     * @param <T> 业务数据类型
     * @param data 要返回给调用方的业务数据，可为 null
     * @return 包含业务数据与当前 traceId 的成功响应
     */
    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(0, "OK", data, TraceContext.getOrCreate());
    }

    /**
     * 构造失败响应。
     *
     * <p>业务状态码和错误提示由调用方指定，data 固定为 null，并自动附带当前请求的 traceId。</p>
     *
     * @param <T> 响应中 data 的声明类型（失败时该字段为 null）
     * @param code 业务错误码
     * @param message 返回给调用方的错误提示
     * @return 包含错误码、错误提示与当前 traceId 的失败响应
     */
    public static <T> ApiResponse<T> error(int code, String message) {
        return new ApiResponse<>(code, message, null, TraceContext.getOrCreate());
    }
}
