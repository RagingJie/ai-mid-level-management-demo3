package com.example.aimiddle.common;

import org.slf4j.MDC;

import java.util.UUID;

public final class TraceContext {

    public static final String HEADER = "X-Trace-Id";
    public static final String MDC_KEY = "traceId";

    private static final ThreadLocal<String> HOLDER = new ThreadLocal<>();

    private TraceContext() {
    }

    public static String newTraceId() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    public static void set(String traceId) {
        HOLDER.set(traceId);
        MDC.put(MDC_KEY, traceId);
    }

    public static String get() {
        return HOLDER.get();
    }

    public static String getOrCreate() {
        String traceId = HOLDER.get();
        if (traceId == null) {
            traceId = newTraceId();
            set(traceId);
        }
        return traceId;
    }

    public static void clear() {
        HOLDER.remove();
        MDC.remove(MDC_KEY);
    }
}
