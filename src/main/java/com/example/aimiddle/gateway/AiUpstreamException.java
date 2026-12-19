package com.example.aimiddle.gateway;

import com.example.aimiddle.common.ApiException;
import com.example.aimiddle.common.ErrorCode;

/**
 * 底座调用异常：publicMessage 可返回给调用方，detail 仅用于服务端日志。
 */
public class AiUpstreamException extends ApiException {

    private final String detail;

    public AiUpstreamException(ErrorCode errorCode, String publicMessage, String detail) {
        super(errorCode, publicMessage);
        this.detail = detail;
    }

    public String getDetail() {
        return detail;
    }
}
