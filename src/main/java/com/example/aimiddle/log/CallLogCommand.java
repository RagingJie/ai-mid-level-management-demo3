package com.example.aimiddle.log;

import com.example.aimiddle.gateway.TokenUsage;

/**
 * 业务层写入调用日志时使用的命令对象（尚未落库的日志草稿）。
 * 业务服务只负责填写场景、结果、用量与原始摘要；
 * id、traceId、createdAt 以及摘要/错误信息的脱敏与截断由 CallLogService 在写入时统一补齐。
 * 推荐通过 {@link #success}、{@link #blocked}、{@link #failed} 三个静态工厂方法创建，以保证状态字段的一致性。
 *
 * @param scene           业务场景：CHAT / RAG_ASK / STUDENT_PROFILE
 * @param method          业务入口的 HTTP 方法（POST 或 GET）
 * @param path            业务入口路径
 * @param provider        AI 底座标识；学生画像传 null，敏感词拦截时仍传入配置的底座标识用于记录
 * @param model           模型名；学生画像传 null，敏感词拦截时仍传入配置的模型名用于记录
 * @param status          调用状态：SUCCESS / BLOCKED / FAILED
 * @param httpStatus      本次业务响应对应的 HTTP 状态码
 * @param latencyMs       本次业务处理的整体耗时（毫秒）
 * @param usage           token 用量；未调用底座或失败、拦截时为 null
 * @param requestSummary  请求摘要原文（写入数据库前由日志服务脱敏并截断）
 * @param responseSummary 响应摘要原文；失败与拦截时为 null
 * @param sensitiveHit    是否命中敏感词；仅输入被拦截（BLOCKED）时为 true
 * @param errorCode       失败/拦截时的业务错误码；成功时为 null
 * @param errorMessage    失败/拦截说明或上游错误详情（落库前由日志服务脱敏并截断）；成功时为 null
 */
public record CallLogCommand(
        /** 业务场景：CHAT（对话）、RAG_ASK（知识库问答）、STUDENT_PROFILE（学生画像）。 */
        String scene,
        /** 业务入口的 HTTP 方法：对话与知识库问答为 POST，学生画像为 GET。 */
        String method,
        /** 业务入口路径；学生画像记录模板路径，不包含真实学号。 */
        String path,
        /** AI 底座标识（mock/deepseek/qwen 等）；学生画像传 null，敏感词拦截时仍传入配置的底座标识。 */
        String provider,
        /** 底座模型名；学生画像传 null，敏感词拦截时仍传入配置的模型名。 */
        String model,
        /** 调用状态：SUCCESS 成功、BLOCKED 敏感词拦截且未调用底座、FAILED 异常失败。 */
        String status,
        /** 本次业务响应对应的 HTTP 状态码。 */
        int httpStatus,
        /** 本次业务处理的整体耗时（毫秒），从业务方法开始时计时。 */
        long latencyMs,
        /** 底座返回的 token 用量；未调用底座或失败、拦截时为 null。 */
        TokenUsage usage,
        /** 请求摘要原文：尚未脱敏、未截断，由日志服务落库前统一处理。 */
        String requestSummary,
        /** 响应摘要原文：仅成功时有值，失败与拦截时为 null；落库前统一脱敏、截断。 */
        String responseSummary,
        /** 是否命中敏感词：仅输入被拦截（BLOCKED）时为 true。 */
        boolean sensitiveHit,
        /** 失败/拦截时的业务错误码；成功时为 null。 */
        Integer errorCode,
        /** 失败/拦截说明或上游错误详情；成功时为 null，落库前统一脱敏、截断。 */
        String errorMessage) {

    /**
     * 构造 SUCCESS（成功）命令：HTTP 状态码固定为 200，未命中敏感词，无错误码与错误信息。
     *
     * @param scene           业务场景
     * @param method          业务入口的 HTTP 方法
     * @param path            业务入口路径
     * @param provider        AI 底座标识
     * @param model           模型名
     * @param latencyMs       本次业务处理的整体耗时（毫秒）
     * @param usage           底座返回的 token 用量；不调用底座时可为 null
     * @param requestSummary  请求摘要原文（未脱敏）
     * @param responseSummary 响应摘要原文（未脱敏，对于对话/RAG 应为已净化的对外正文）
     * @return 状态为 SUCCESS 的调用日志命令
     */
    public static CallLogCommand success(String scene, String method, String path, String provider, String model,
                                         long latencyMs, TokenUsage usage, String requestSummary, String responseSummary) {
        // sensitiveHit=false，errorCode 与 errorMessage 均为 null
        return new CallLogCommand(scene, method, path, provider, model, "SUCCESS", 200, latencyMs,
                usage, requestSummary, responseSummary, false, null, null);
    }

    /**
     * 构造 BLOCKED（敏感词拦截）命令：表示输入命中敏感词、已在调用底座前拦截。
     * usage 与 responseSummary 固定为 null，sensitiveHit 为 true，并记录拦截对应的 HTTP 状态码与业务错误码。
     *
     * @param scene          业务场景
     * @param method         业务入口的 HTTP 方法
     * @param path           业务入口路径
     * @param provider       AI 底座标识（仅用于记录配置，未实际调用）
     * @param model          模型名（仅用于记录配置，未实际调用）
     * @param latencyMs      本次业务处理的整体耗时（毫秒）
     * @param httpStatus     拦截对应的 HTTP 状态码（敏感词为 422）
     * @param errorCode      拦截对应的业务错误码（敏感词为 42201）
     * @param requestSummary 请求摘要原文（未脱敏，落库时其中命中的敏感词会被替换为 ***）
     * @param errorMessage   拦截说明（如"输入命中敏感词，已在调用底座前拦截"）
     * @return 状态为 BLOCKED 的调用日志命令
     */
    public static CallLogCommand blocked(String scene, String method, String path, String provider, String model,
                                         long latencyMs, int httpStatus, int errorCode, String requestSummary,
                                         String errorMessage) {
        // usage 和 responseSummary 传 null：被拦截时没有调用底座，也没有模型回答
        return new CallLogCommand(scene, method, path, provider, model, "BLOCKED", httpStatus, latencyMs,
                null, requestSummary, null, true, errorCode, errorMessage);
    }

    /**
     * 构造 FAILED（失败）命令：底座调用失败或业务处理异常时使用。
     * usage 与 responseSummary 固定为 null，sensitiveHit 为 false，并记录失败对应的 HTTP 状态码与业务错误码。
     *
     * @param scene          业务场景
     * @param method         业务入口的 HTTP 方法
     * @param path           业务入口路径
     * @param provider       AI 底座标识；未调用底座的处理失败可为 null
     * @param model          模型名；未调用底座的处理失败可为 null
     * @param latencyMs      本次业务处理的整体耗时（毫秒）
     * @param httpStatus     失败对应的 HTTP 状态码
     * @param errorCode      失败对应的业务错误码
     * @param requestSummary 请求摘要原文（未脱敏）
     * @param errorMessage   失败说明或上游错误详情（可能含原始敏感信息，落库前由日志服务脱敏并截断）
     * @return 状态为 FAILED 的调用日志命令
     */
    public static CallLogCommand failed(String scene, String method, String path, String provider, String model,
                                        long latencyMs, int httpStatus, int errorCode, String requestSummary,
                                        String errorMessage) {
        // usage 和 responseSummary 传 null：失败时没有可用的底座用量与对外回答
        return new CallLogCommand(scene, method, path, provider, model, "FAILED", httpStatus, latencyMs,
                null, requestSummary, null, false, errorCode, errorMessage);
    }
}
