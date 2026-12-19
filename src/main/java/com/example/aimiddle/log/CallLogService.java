package com.example.aimiddle.log;

import com.example.aimiddle.common.ApiException;
import com.example.aimiddle.common.ErrorCode;
import com.example.aimiddle.common.TraceContext;
import com.example.aimiddle.config.SecurityProperties;
import com.example.aimiddle.gateway.TokenUsage;
import com.example.aimiddle.security.OutputSanitizer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;

/**
 * 调用日志应用服务：衔接业务层与数据访问层。
 *
 * <p>写入时负责补齐 id（null，由数据库生成）、traceId、createdAt，并对请求摘要、响应摘要、
 * 错误信息统一做“先脱敏、后截断”（默认最多 500 字符，超出追加 "..."）；对 path、provider、model
 * 等定长列做硬截断。日志写入失败只打印告警，不影响主业务结果，也不会记录 API Key。
 * 查询时负责校验分页参数、规范化过滤条件并组装分页结果。
 */
@Service
public class CallLogService {

    /** 本类日志记录器：只在调用日志写入失败时输出告警。 */
    private static final Logger log = LoggerFactory.getLogger(CallLogService.class);

    /** 调用日志仓储：负责 call_log 表的插入、计数与分页查询。 */
    private final CallLogRepository repository;
    /** 统一出口净化器：对摘要与错误信息先脱敏 PII、再替换敏感词。 */
    private final OutputSanitizer outputSanitizer;
    /** 安全配置：提供摘要最大长度 summaryMaxLength（来自 app.security.summary-max-length，默认 500）。 */
    private final SecurityProperties securityProperties;

    /**
     * 构造器：由 Spring 注入仓储、净化器与安全配置。
     *
     * @param repository         调用日志仓储
     * @param outputSanitizer    统一出口净化器
     * @param securityProperties 安全配置（摘要最大长度等）
     */
    public CallLogService(CallLogRepository repository, OutputSanitizer outputSanitizer,
                          SecurityProperties securityProperties) {
        this.repository = repository;
        this.outputSanitizer = outputSanitizer;
        this.securityProperties = securityProperties;
    }

    /**
     * 写入调用日志。日志写入失败不影响主业务结果；写入前统一脱敏并截断，绝不记录 API Key。
     *
     * <p>具体做法：traceId 取当前线程的 TraceContext（没有则创建），createdAt 取当前时间；
     * 请求摘要、响应摘要与错误信息先经 OutputSanitizer 做 PII 脱敏和敏感词替换，再截断到
     * summaryMaxLength（默认 500 字符，超出部分追加 "..."）；path、provider、model 则按列宽硬截断。
     * 任何写入过程中的异常都会被捕获并转为告警日志，不会向调用方抛出。
     *
     * @param command 业务层组装好的日志命令，其摘要与错误信息为尚未脱敏的原文
     */
    public void record(CallLogCommand command) {
        try {
            // token 用量整体可能为 null（未调用底座、失败或拦截），下面逐个字段判空后再取
            TokenUsage usage = command.usage();
            // 组装待落库的日志行：id 交给数据库生成，traceId 与创建时间在这里补齐，摘要统一脱敏截断
            CallLog row = new CallLog(
                    null,
                    TraceContext.getOrCreate(),
                    command.scene(),
                    command.method(),
                    // path、provider、model 对应定长列，超长时直接截取前 N 个字符（不加省略号）
                    cut(command.path(), 255),
                    cut(command.provider(), 32),
                    cut(command.model(), 128),
                    command.status(),
                    command.httpStatus(),
                    command.latencyMs(),
                    usage == null ? null : usage.promptTokens(),
                    usage == null ? null : usage.completionTokens(),
                    usage == null ? null : usage.totalTokens(),
                    // 摘要与错误信息：先脱敏 PII、再替换敏感词，最后截断（默认 500 字符并追加 "..."）
                    safeSummary(command.requestSummary()),
                    safeSummary(command.responseSummary()),
                    command.sensitiveHit(),
                    command.errorCode(),
                    safeSummary(command.errorMessage()),
                    LocalDateTime.now());
            repository.insert(row);
        } catch (Exception ex) {
            // 写日志失败不能影响主业务：只打印告警（不打印可能含敏感信息的正文）
            log.warn("写入调用日志失败 traceId={} reason={}", TraceContext.getOrCreate(), ex.getMessage());
        }
    }

    /**
     * 分页查询调用日志，过滤条件之间为 AND 关系，结果按日志 id 倒序（最新在前）。
     *
     * @param page    页码，从 1 开始
     * @param size    每页条数，必须在 1 到 100 之间
     * @param scene   场景过滤，可选；空白字符串视为不过滤
     * @param status  状态过滤，可选；空白字符串视为不过滤
     * @param traceId 链路 ID 精确过滤，可选；空白字符串视为不过滤
     * @return 分页结果，包含当前页日志列表和满足过滤条件的总条数
     * @throws ApiException page 小于 1 或 size 不在 1~100 之间时抛出 VALIDATION_ERROR
     */
    public CallLogPage query(int page, int size, String scene, String status, String traceId) {
        if (page < 1) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "page 必须大于等于 1");
        }
        if (size < 1 || size > 100) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "size 必须在 1 到 100 之间");
        }
        // 过滤值规范化：去首尾空白，只有空白字符时视为未传（null）
        String sceneFilter = normalizeFilter(scene);
        String statusFilter = normalizeFilter(status);
        String traceFilter = normalizeFilter(traceId);
        // 先统计满足过滤条件的总条数，供前端计算总页数
        long total = repository.count(sceneFilter, statusFilter, traceFilter);
        // 再查当前页的数据；两者使用同一组过滤条件，保证 total 与 items 口径一致
        return new CallLogPage(page, size, total,
                repository.findPage(page, size, sceneFilter, statusFilter, traceFilter));
    }

    /**
     * 对摘要、错误信息等文本做统一净化：先脱敏 PII、替换敏感词，再截断到配置的最大长度。
     * 顺序不能颠倒，否则先截断可能让敏感信息失去完整格式而躲过脱敏。
     *
     * @param text 原始文本，可为 null
     * @return 净化并截断后的文本（超出长度时末尾追加 "..."）；入参为 null 时返回 null
     */
    private String safeSummary(String text) {
        return outputSanitizer.sanitizeAndTruncate(text, securityProperties.getSummaryMaxLength());
    }

    /**
     * 规范化查询过滤值：有可见文本时去除首尾空白，否则视为未传该过滤条件。
     *
     * @param value 原始查询参数，可为 null
     * @return 去除首尾空白后的过滤值；value 为 null 或只含空白时返回 null
     */
    private String normalizeFilter(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }

    /**
     * 对定长列文本做硬截断（不追加省略号）。
     *
     * @param value     原始文本，可为 null
     * @param maxLength 最大保留的字符数，例如 path 255、provider 32、model 128
     * @return 原文本（未超长时）或只保留前 maxLength 个字符的结果；入参为 null 时返回 null
     */
    private String cut(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        // 未超长原样返回，超长时用 substring 取前 maxLength 个字符
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }
}
