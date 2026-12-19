package com.example.aimiddle.log;

import java.time.LocalDateTime;

/**
 * 调用日志记录对象，对应数据库 call_log 表的一行，既用于写入也用于查询返回。
 *
 * <p>关键约定：
 * <ul>
 *   <li>{@code scene} 场景共有三种：{@code CHAT}（对话）、{@code RAG_ASK}（知识库问答）、
 *       {@code STUDENT_PROFILE}（学生画像）；</li>
 *   <li>{@code status} 状态共有三种：{@code SUCCESS} 成功、{@code BLOCKED} 输入命中敏感词且未调用底座、
 *       {@code FAILED} 底座调用或处理发生异常；</li>
 *   <li>{@code requestSummary}、{@code responseSummary}、{@code errorMessage} 落库前都会先做 PII 脱敏
 *       和敏感词替换，再截断到配置长度（默认 500 字符，超出追加 "..."）；</li>
 *   <li>失败与拦截时 {@code responseSummary} 为 null，{@code errorCode}、{@code errorMessage} 有值；
 *       成功时两者为 null。</li>
 * </ul>
 *
 * @param id               自增主键；写入前为 null，由数据库生成
 * @param traceId          链路追踪 ID，与响应体 traceId、响应头 X-Trace-Id 一致
 * @param scene            业务场景：CHAT / RAG_ASK / STUDENT_PROFILE
 * @param method           业务入口的 HTTP 方法，如 POST、GET
 * @param path             业务入口路径；学生画像统一记录路径模板，不出现真实学号
 * @param provider         AI 底座标识（mock/deepseek/qwen 等）；学生画像等不经过底座的场景为 null（敏感词拦截时仍记录配置的底座标识）
 * @param model            模型名；学生画像等不经过底座的场景为 null（敏感词拦截时仍记录配置的模型名）
 * @param status           调用状态：SUCCESS / BLOCKED / FAILED
 * @param httpStatus       本次业务响应对应的 HTTP 状态码（成功为 200）
 * @param latencyMs        本次业务处理的整体耗时（毫秒）；与对话响应中的底座耗时含义不同
 * @param promptTokens     提示词 token 数；由底座返回，未调用底座或失败、拦截时为 null
 * @param completionTokens 生成 token 数；由底座返回，未调用底座或失败、拦截时为 null
 * @param totalTokens      总 token 数；由底座返回，未调用底座或失败、拦截时为 null
 * @param requestSummary   请求摘要（已脱敏、已截断）
 * @param responseSummary  响应摘要（已脱敏、已截断）；失败与拦截时为 null
 * @param sensitiveHit     是否命中敏感词；仅输入被敏感词拦截（BLOCKED）时为 true
 * @param errorCode        失败/拦截时的业务错误码（与响应体 code 一致）；成功为 null
 * @param errorMessage     失败/拦截说明或上游错误详情（已脱敏、已截断）；成功为 null
 * @param createdAt        日志写入时间（服务器本地时间）
 */
public record CallLog(
        /** 自增主键：写入前为 null，插入后由数据库生成；查询结果按该列倒序即最新在前。 */
        Long id,
        /** 链路追踪 ID（32 位无连字符 UUID 字符串），同一次请求的日志、响应与响应头共用。 */
        String traceId,
        /** 业务场景：CHAT（对话）、RAG_ASK（知识库问答）、STUDENT_PROFILE（学生画像）。 */
        String scene,
        /** 业务入口的 HTTP 方法，如 POST 或 GET。 */
        String method,
        /** 业务入口路径；学生画像为模板路径 /api/v1/students/{studentId}/profile。 */
        String path,
        /** AI 底座标识（mock/deepseek/qwen 等）；学生画像为 null，敏感词拦截时仍记录配置的底座标识。 */
        String provider,
        /** 底座模型名；学生画像为 null，敏感词拦截时仍记录配置的模型名。 */
        String model,
        /** 调用状态：SUCCESS 成功；BLOCKED 输入命中敏感词且未调用底座；FAILED 底座或处理异常。 */
        String status,
        /** 本次业务响应对应的 HTTP 状态码，例如成功 200、敏感词拦截 422、上游失败 502 等。 */
        Integer httpStatus,
        /** 本次业务处理的整体耗时（毫秒）；注意不是对话响应里只统计底座调用的 latencyMs。 */
        Long latencyMs,
        /** 输入提示词 token 数：来自底座响应；未调用底座或失败、拦截时为 null。 */
        Integer promptTokens,
        /** 模型生成的 token 数：来自底座响应；未调用底座或失败、拦截时为 null。 */
        Integer completionTokens,
        /** 总 token 数：来自底座响应；未调用底座或失败、拦截时为 null。 */
        Integer totalTokens,
        /** 请求摘要（已脱敏并截断）：CHAT 为逐行 "[role] content"，RAG_ASK 为问题正文，STUDENT_PROFILE 为脱敏学号 JSON。 */
        String requestSummary,
        /** 响应摘要（已脱敏并截断）：成功时为净化后的回答或脱敏画像 JSON；FAILED 与 BLOCKED 时为 null。 */
        String responseSummary,
        /** 是否命中敏感词：仅输入命中敏感词被拦截（BLOCKED）时为 true，其余情况为 false。 */
        Boolean sensitiveHit,
        /** 失败或拦截时的业务错误码（与响应体 code 一致）；成功时为 null。 */
        Integer errorCode,
        /** 失败或拦截说明、上游错误详情（已脱敏并截断）；成功时为 null。 */
        String errorMessage,
        /** 日志写入时间（服务器本地时间）。 */
        LocalDateTime createdAt) {
}
