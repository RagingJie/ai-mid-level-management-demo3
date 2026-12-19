package com.example.aimiddle.gateway;

import com.example.aimiddle.common.ApiException;
import com.example.aimiddle.common.ErrorCode;

/**
 * 底座调用异常：publicMessage 可返回给调用方，detail 仅用于服务端日志。
 * <p>
 * 继承 {@link ApiException}，由统一异常处理按 errorCode 生成对外响应。
 * 把对外提示与内部细节分开，避免把上游原始响应体等排障信息暴露给调用方。
 */
public class AiUpstreamException extends ApiException {

    /** 仅用于服务端日志排障的内部错误细节，不应直接返回给调用方。 */
    private final String detail;

    /**
     * 创建底座调用异常。
     *
     * @param errorCode 统一错误码，决定响应的 HTTP 状态码与业务错误码
     * @param publicMessage 可以安全返回给调用方的中文提示
     * @param detail 仅供服务端日志使用的内部错误细节
     */
    public AiUpstreamException(ErrorCode errorCode, String publicMessage, String detail) {
        super(errorCode, publicMessage);
        this.detail = detail;
    }

    /**
     * 获取仅用于服务端日志的错误细节。
     *
     * @return 内部错误细节
     */
    public String getDetail() {
        return detail;
    }
}
