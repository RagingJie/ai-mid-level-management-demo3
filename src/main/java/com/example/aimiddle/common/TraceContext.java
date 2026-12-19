package com.example.aimiddle.common;

import org.slf4j.MDC;

import java.util.UUID;

/**
 * 链路追踪上下文工具类。
 *
 * <p>为当前线程保存一个 traceId，并同步写入 SLF4J MDC 的 {@code traceId} 键，
 * 让同一次请求的日志能够通过该标识关联。上下文只对当前线程可见，
 * 由 {@link TraceIdFilter} 在请求开始时设置，并在 finally 中清理，避免线程池复用导致串号。</p>
 */
public final class TraceContext {

    /** 回传 traceId 的 HTTP 响应头名称：{@code X-Trace-Id}。 */
    public static final String HEADER = "X-Trace-Id";
    /** traceId 在 SLF4J MDC 中使用的键名：{@code traceId}。 */
    public static final String MDC_KEY = "traceId";

    /** 当前线程绑定的 traceId；只在当前线程内有效，不会自动传递给子线程。 */
    private static final ThreadLocal<String> HOLDER = new ThreadLocal<>();

    /**
     * 工具类不允许实例化，私有构造器仅用于阻止外部创建对象。
     */
    private TraceContext() {
    }

    /**
     * 生成一个新的随机 traceId。
     *
     * @return 去掉连字符后的 32 位 UUID 字符串（小写十六进制）
     */
    public static String newTraceId() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    /**
     * 将 traceId 绑定到当前线程并写入 SLF4J MDC，供后续日志使用。
     *
     * @param traceId 要绑定的链路追踪标识
     */
    public static void set(String traceId) {
        HOLDER.set(traceId);
        MDC.put(MDC_KEY, traceId);
    }

    /**
     * 读取当前线程已绑定的 traceId。
     *
     * @return 当前线程的 traceId；尚未设置时为 null
     */
    public static String get() {
        return HOLDER.get();
    }

    /**
     * 获取当前线程的 traceId，不存在时生成一个新的并完成绑定。
     *
     * @return 当前线程已有的或新创建的 traceId
     */
    public static String getOrCreate() {
        // 先读取当前线程已有值；没有则生成并写入 ThreadLocal 与 MDC
        String traceId = HOLDER.get();
        if (traceId == null) {
            traceId = newTraceId();
            set(traceId);
        }
        return traceId;
    }

    /**
     * 清理当前线程的 traceId，并同步移除 SLF4J MDC 中的对应键，避免线程复用时残留上下文。
     */
    public static void clear() {
        HOLDER.remove();
        MDC.remove(MDC_KEY);
    }
}
