package com.example.aimiddle.common;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * 链路追踪 ID 入口过滤器。
 *
 * <p>以最高优先级执行，为每个 HTTP 请求生成一个新的 32 位 traceId（不沿用调用方请求头），
 * 绑定到 {@link TraceContext}（ThreadLocal 与 SLF4J MDC），并通过响应头
 * {@code X-Trace-Id} 回传。请求结束后在 finally 中清理上下文，避免线程复用造成 traceId 串用。</p>
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class TraceIdFilter extends OncePerRequestFilter {

    /**
     * 为当前请求初始化 traceId，设置响应头，执行后续过滤链，并在完成后清理上下文。
     *
     * <p>即使下游抛出异常，finally 中的清理逻辑也会执行。</p>
     *
     * @param request 当前 HTTP 请求
     * @param response 当前 HTTP 响应
     * @param filterChain 后续过滤器链
     * @throws ServletException 下游过滤器或业务处理抛出的 Servlet 异常
     * @throws IOException 下游处理过程中发生的 I/O 异常
     */
    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        // 每个请求独立生成新的 32 位 traceId，不读取客户端传入值
        String traceId = TraceContext.newTraceId();
        TraceContext.set(traceId);
        response.setHeader(TraceContext.HEADER, traceId);
        try {
            filterChain.doFilter(request, response);
        } finally {
            TraceContext.clear();
        }
    }
}
