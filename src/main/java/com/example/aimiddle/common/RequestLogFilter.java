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
 * 请求访问日志过滤器。
 *
 * <p>通过 SLF4J 的 INFO 级别，在每次 HTTP 请求进入时记录一条 [REQ ] 日志，
 * 结束时在 finally 中记录一条 [RESP] 日志，内容包含 traceId、HTTP 方法与状态码、耗时。
 * 排序在 {@link TraceIdFilter} 之后（{@code HIGHEST_PRECEDENCE + 1}），因此可复用其写入的 traceId。</p>
 *
 * <p>日志内容仅包含 traceId、HTTP 方法、脱敏后的请求路径、状态码与耗时；不打印请求体、请求头、
 * 查询参数或 API Key。路径会先对学生画像中的学号打码，再执行 PII 脱敏和敏感词替换。</p>
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
public class RequestLogFilter extends OncePerRequestFilter {

    /** 访问日志记录器，用于输出请求开始与完成日志。 */
    private static final Logger log = LoggerFactory.getLogger(RequestLogFilter.class);
    /**
     * 匹配 {@code /api/v1/students/{学号}/profile}（末尾斜杠可选）的路径，
     * 用于把学号单独分组并在写日志前脱敏。
     */
    private static final Pattern STUDENT_PROFILE_PATH =
            Pattern.compile("^(/api/v1/students/)([^/]+)(/profile/?)$");

    /** 统一出口净化器，对日志路径执行 PII 脱敏和敏感词替换。 */
    private final OutputSanitizer outputSanitizer;
    /** 数据脱敏器，此处用于对学生画像路径中的学号打码。 */
    private final DataMasker dataMasker;

    /**
     * 注入日志路径处理所需的脱敏组件。
     *
     * @param outputSanitizer 统一出口净化器
     * @param dataMasker 数据脱敏器
     */
    public RequestLogFilter(OutputSanitizer outputSanitizer, DataMasker dataMasker) {
        this.outputSanitizer = outputSanitizer;
        this.dataMasker = dataMasker;
    }

    /**
     * 在请求进入时记录开始日志，执行后续过滤链，并在结束时记录状态码和耗时。
     *
     * <p>无论下游是否抛出异常，finally 中的完成日志都会执行；异常本身不会被本过滤器吞掉。</p>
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
        // 获取当前请求的 traceId；若尚未创建则自动生成并绑定
        String traceId = TraceContext.getOrCreate();
        // HTTP 请求方法，例如 GET、POST
        String method = request.getMethod();
        // 可安全写入日志的路径：学生学号、PII 与敏感词均已被处理
        String path = safePath(request.getRequestURI());
        // 单调递增的纳秒时间戳，仅用于计算耗时，不受系统时钟调整影响
        long started = System.nanoTime();

        log.info("[REQ ] 收到请求 {} {} traceId={}", method, path, traceId);
        try {
            filterChain.doFilter(request, response);
        } finally {
            // 用纳秒差换算为整数毫秒
            long elapsedMs = (System.nanoTime() - started) / 1_000_000;
            log.info("[RESP] 请求完成 {} {} -> HTTP {}，耗时 {} ms traceId={}",
                    method, path, response.getStatus(), elapsedMs, traceId);
        }
    }

    /**
     * 将原始请求路径处理为可安全写入日志的文本。
     *
     * <p>学生画像路径中的学号先调用 {@link DataMasker#maskStudentId(String)} 打码，
     * 随后所有路径统一交给 {@link OutputSanitizer#sanitize(String)} 执行 PII 脱敏与敏感词替换。</p>
     *
     * @param rawPath 原始请求路径（来自 {@link HttpServletRequest#getRequestURI()}）
     * @return 脱敏后的安全路径；rawPath 为 null 或空串时返回空字符串
     */
    private String safePath(String rawPath) {
        if (rawPath == null || rawPath.isEmpty()) {
            return "";
        }
        // 保存正在处理的路径副本，后续可能被替换为学号脱敏版本
        String path = rawPath;
        // 用正则拆分学生画像路径，以便只对中间的学号段做定向打码
        Matcher matcher = STUDENT_PROFILE_PATH.matcher(path);
        if (matcher.matches()) {
            path = matcher.group(1) + dataMasker.maskStudentId(matcher.group(2)) + matcher.group(3);
        }
        return outputSanitizer.sanitize(path);
    }
}
