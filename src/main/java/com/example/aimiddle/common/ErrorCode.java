package com.example.aimiddle.common;

import org.springframework.http.HttpStatus;

/**
 * 统一业务错误码定义。
 *
 * <p>每个枚举常量同时描述业务状态码、应返回的 HTTP 状态和默认提示文案，
 * 供业务异常与全局异常处理器统一映射错误响应。</p>
 */
public enum ErrorCode {

    /** 请求参数缺失、格式错误或未通过业务校验。 */
    VALIDATION_ERROR(40001, HttpStatus.BAD_REQUEST, "请求参数不合法"),
    /** 待处理的文档内容为空。 */
    EMPTY_DOCUMENT(40002, HttpStatus.BAD_REQUEST, "文档内容为空"),
    /** 请求的接口或资源不存在。 */
    NOT_FOUND(40400, HttpStatus.NOT_FOUND, "接口不存在"),
    /** 按学号未找到对应学生。 */
    STUDENT_NOT_FOUND(40401, HttpStatus.NOT_FOUND, "学生不存在"),
    /** 按标识未找到对应文档。 */
    DOCUMENT_NOT_FOUND(40402, HttpStatus.NOT_FOUND, "文档不存在"),
    /** 请求路径存在，但不支持当前 HTTP 方法。 */
    METHOD_NOT_ALLOWED(40501, HttpStatus.METHOD_NOT_ALLOWED, "请求方法不支持"),
    /** 上传文件大小超过服务端限制。 */
    FILE_TOO_LARGE(41301, HttpStatus.PAYLOAD_TOO_LARGE, "上传文件过大"),
    /** 上传文件类型不受支持，仅允许 .txt 和 .md。 */
    UNSUPPORTED_FILE_TYPE(41501, HttpStatus.UNSUPPORTED_MEDIA_TYPE, "仅支持 .txt 和 .md 文件"),
    /** 请求的 Content-Type 不受当前接口支持。 */
    UNSUPPORTED_MEDIA_TYPE(41502, HttpStatus.UNSUPPORTED_MEDIA_TYPE, "请求 Content-Type 暂不支持"),
    /** 用户输入命中敏感词。 */
    SENSITIVE_CONTENT(42201, HttpStatus.UNPROCESSABLE_ENTITY, "输入内容包含敏感词，请修改后重试"),
    /** 未被其他处理器专门映射的服务器内部异常。 */
    INTERNAL_ERROR(50000, HttpStatus.INTERNAL_SERVER_ERROR, "服务器内部错误"),
    /** 文本向量化、向量解析或向量维度校验失败。 */
    EMBEDDING_ERROR(50002, HttpStatus.INTERNAL_SERVER_ERROR, "文本向量化失败"),
    /** AI 底座鉴权失败，例如 API Key 无效。 */
    AI_UPSTREAM_AUTH_ERROR(50201, HttpStatus.BAD_GATEWAY, "AI 底座鉴权失败，请检查 API Key 配置"),
    /** AI 底座调用失败，例如网络错误或返回异常响应。 */
    AI_UPSTREAM_ERROR(50202, HttpStatus.BAD_GATEWAY, "AI 底座调用失败，请稍后重试"),
    /** AI 底座触发限流或账户额度不足。 */
    AI_UPSTREAM_RATE_LIMITED(42901, HttpStatus.TOO_MANY_REQUESTS, "AI 底座限流或额度不足，请稍后重试"),
    /** 等待 AI 底座响应超时。 */
    AI_UPSTREAM_TIMEOUT(50401, HttpStatus.GATEWAY_TIMEOUT, "AI 底座响应超时，请稍后重试");

    /** 对外的业务状态码，与 HTTP 状态码分开编号。 */
    private final int code;
    /** 该错误应映射的 HTTP 状态码。 */
    private final HttpStatus httpStatus;
    /** 未指定自定义消息时返回给调用方的中文默认提示。 */
    private final String defaultMessage;

    /**
     * 初始化错误码常量。
     *
     * @param code 业务状态码
     * @param httpStatus 对应的 HTTP 状态码
     * @param defaultMessage 默认中文提示文案
     */
    ErrorCode(int code, HttpStatus httpStatus, String defaultMessage) {
        this.code = code;
        this.httpStatus = httpStatus;
        this.defaultMessage = defaultMessage;
    }

    /**
     * 获取业务状态码。
     *
     * @return 业务状态码
     */
    public int getCode() {
        return code;
    }

    /**
     * 获取该错误对应的 HTTP 状态码。
     *
     * @return HTTP 状态码
     */
    public HttpStatus getHttpStatus() {
        return httpStatus;
    }

    /**
     * 获取默认中文提示文案。
     *
     * @return 默认提示文案
     */
    public String getDefaultMessage() {
        return defaultMessage;
    }
}
