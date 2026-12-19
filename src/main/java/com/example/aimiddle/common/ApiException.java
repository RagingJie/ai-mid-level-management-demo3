package com.example.aimiddle.common;

/**
 * 业务异常。
 *
 * <p>用于在业务代码中携带 {@link ErrorCode} 主动抛出；它是非受检异常，
 * 会由 {@link GlobalExceptionHandler} 统一转换为对应 HTTP 状态码的 {@link ApiResponse}。</p>
 */
public class ApiException extends RuntimeException {

    /** 异常对应的错误码，决定响应的 HTTP 状态、业务状态码和默认提示。 */
    private final ErrorCode errorCode;

    /**
     * 使用错误码的默认提示文案创建业务异常。
     *
     * @param errorCode 异常对应的错误码
     */
    public ApiException(ErrorCode errorCode) {
        this(errorCode, errorCode.getDefaultMessage());
    }

    /**
     * 使用自定义提示文案创建业务异常。
     *
     * @param errorCode 异常对应的错误码
     * @param message 返回给调用方的业务提示，覆盖错误码的默认文案
     */
    public ApiException(ErrorCode errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    /**
     * 获取异常携带的错误码。
     *
     * @return 异常对应的错误码
     */
    public ErrorCode getErrorCode() {
        return errorCode;
    }
}
