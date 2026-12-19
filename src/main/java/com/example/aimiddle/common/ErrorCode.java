package com.example.aimiddle.common;

import org.springframework.http.HttpStatus;

public enum ErrorCode {

    VALIDATION_ERROR(40001, HttpStatus.BAD_REQUEST, "请求参数不合法"),
    EMPTY_DOCUMENT(40002, HttpStatus.BAD_REQUEST, "文档内容为空"),
    NOT_FOUND(40400, HttpStatus.NOT_FOUND, "接口不存在"),
    STUDENT_NOT_FOUND(40401, HttpStatus.NOT_FOUND, "学生不存在"),
    DOCUMENT_NOT_FOUND(40402, HttpStatus.NOT_FOUND, "文档不存在"),
    METHOD_NOT_ALLOWED(40501, HttpStatus.METHOD_NOT_ALLOWED, "请求方法不支持"),
    FILE_TOO_LARGE(41301, HttpStatus.PAYLOAD_TOO_LARGE, "上传文件过大"),
    UNSUPPORTED_FILE_TYPE(41501, HttpStatus.UNSUPPORTED_MEDIA_TYPE, "仅支持 .txt 和 .md 文件"),
    UNSUPPORTED_MEDIA_TYPE(41502, HttpStatus.UNSUPPORTED_MEDIA_TYPE, "请求 Content-Type 暂不支持"),
    SENSITIVE_CONTENT(42201, HttpStatus.UNPROCESSABLE_ENTITY, "输入内容包含敏感词，请修改后重试"),
    INTERNAL_ERROR(50000, HttpStatus.INTERNAL_SERVER_ERROR, "服务器内部错误"),
    EMBEDDING_ERROR(50002, HttpStatus.INTERNAL_SERVER_ERROR, "文本向量化失败"),
    AI_UPSTREAM_AUTH_ERROR(50201, HttpStatus.BAD_GATEWAY, "AI 底座鉴权失败，请检查 API Key 配置"),
    AI_UPSTREAM_ERROR(50202, HttpStatus.BAD_GATEWAY, "AI 底座调用失败，请稍后重试"),
    AI_UPSTREAM_RATE_LIMITED(42901, HttpStatus.TOO_MANY_REQUESTS, "AI 底座限流或额度不足，请稍后重试"),
    AI_UPSTREAM_TIMEOUT(50401, HttpStatus.GATEWAY_TIMEOUT, "AI 底座响应超时，请稍后重试");

    private final int code;
    private final HttpStatus httpStatus;
    private final String defaultMessage;

    ErrorCode(int code, HttpStatus httpStatus, String defaultMessage) {
        this.code = code;
        this.httpStatus = httpStatus;
        this.defaultMessage = defaultMessage;
    }

    public int getCode() {
        return code;
    }

    public HttpStatus getHttpStatus() {
        return httpStatus;
    }

    public String getDefaultMessage() {
        return defaultMessage;
    }
}
