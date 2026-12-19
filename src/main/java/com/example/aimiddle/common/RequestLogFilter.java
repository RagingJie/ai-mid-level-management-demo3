package com.example.aimiddle.common;

import com.example.aimiddle.security.DataMasker;
import com.example.aimiddle.security.OutputSanitizer;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 每次 HTTP 请求都在控制台打印开始/结束日志，包含 traceId、HTTP 状态码与耗时。
 * 只打印请求方法、脱敏后的路径与耗时，不打印请求体、请求头、查询参数或 API Key。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
public class RequestLogFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(RequestLogFilter.class);
    private static final Pattern STUDENT_PROFILE_PATH =
            Pattern.compile("^(/api/v1/students/)([^/]+)(/profile/?)$");

    private final OutputSanitizer outputSanitizer;
    private final DataMasker dataMasker;

    public RequestLogFilter(OutputSanitizer outputSanitizer, DataMasker dataMasker) {
        this.outputSanitizer = outputSanitizer;
        this.dataMasker = dataMasker;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String traceId = TraceContext.getOrCreate();
        String method = request.getMethod();
        String path = safePath(request.getRequestURI());
        long started = System.nanoTime();

        log.info("[REQ ] 收到请求 {} {} traceId={}", method, path, traceId);
        try {
            filterChain.doFilter(request, response);
        } finally {
            long elapsedMs = (System.nanoTime() - started) / 1_000_000;
            log.info("[RESP] 请求完成 {} {} -> HTTP {}，耗时 {} ms traceId={}",
                    method, path, response.getStatus(), elapsedMs, traceId);
        }
    }

    /**
     * 控制台访问日志同样遵循脱敏要求：学生画像路径里的学号打码，路径中的 PII/敏感词也做净化。
     */
    private String safePath(String rawPath) {
        if (rawPath == null || rawPath.isEmpty()) {
            return "";
        }
        String path = rawPath;
        Matcher matcher = STUDENT_PROFILE_PATH.matcher(path);
        if (matcher.matches()) {
            path = matcher.group(1) + dataMasker.maskStudentId(matcher.group(2)) + matcher.group(3);
        }
        return outputSanitizer.sanitize(path);
    }
}
