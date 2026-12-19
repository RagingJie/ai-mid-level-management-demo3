package com.example.aimiddle.common;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.stream.Collectors;

/**
 * 全局异常处理器。
 *
 * <p>把业务异常和常见的 Spring MVC 参数、上传、路由异常转换为统一的
 * {@link ApiResponse}，并设置对应的 HTTP 状态码。已知异常只返回明确的业务提示；
 * 未识别异常会以 ERROR 级别记录 traceId 和堆栈，但响应中不暴露内部细节。</p>
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    /** 日志记录器，用于在兜底处理时记录未处理异常的 traceId 和堆栈。 */
    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /**
     * 处理业务代码主动抛出的 {@link ApiException}。
     *
     * <p>HTTP 状态与业务状态码取自异常携带的 {@link ErrorCode}，提示文案使用异常消息，
     * 因此业务方可以传入自定义提示覆盖默认文案。</p>
     *
     * @param ex 业务异常
     * @return 携带对应 HTTP 状态和业务错误信息的统一响应
     */
    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ApiResponse<Void>> handleApiException(ApiException ex) {
        // 异常携带的错误码决定 HTTP 状态和业务状态码
        ErrorCode errorCode = ex.getErrorCode();
        return error(errorCode.getHttpStatus().value(), errorCode.getCode(), ex.getMessage());
    }

    /**
     * 处理 Spring MVC 方法参数校验失败异常。
     *
     * <p>汇总字段级错误作为提示；没有字段错误时回退到
     * {@link ErrorCode#VALIDATION_ERROR} 的默认文案，最终以 HTTP 400 返回。</p>
     *
     * @param ex 参数校验异常，包含绑定结果和字段错误
     * @return HTTP 400 的统一校验失败响应
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResponse<Void>> handleMethodArgumentNotValid(MethodArgumentNotValidException ex) {
        // 将每个字段的错误拼成“字段名 提示”，多个字段之间用分号分隔
        String detail = ex.getBindingResult().getFieldErrors().stream()
                .map(fe -> fe.getField() + " " + fe.getDefaultMessage())
                .collect(Collectors.joining("; "));
        return badRequest(detail.isBlank() ? ErrorCode.VALIDATION_ERROR.getDefaultMessage() : "参数校验失败：" + detail);
    }

    /**
     * 处理 Spring MVC 数据绑定或模型属性校验失败异常。
     *
     * <p>处理方式与 {@code MethodArgumentNotValidException} 相同：汇总字段级错误；没有字段错误时回退到
     * {@link ErrorCode#VALIDATION_ERROR} 的默认文案，最终以 HTTP 400 返回。</p>
     *
     * @param ex 数据绑定异常，包含绑定结果和字段错误
     * @return HTTP 400 的统一校验失败响应
     */
    @ExceptionHandler(BindException.class)
    public ResponseEntity<ApiResponse<Void>> handleBindException(BindException ex) {
        // 将每个字段的错误拼成“字段名 提示”，多个字段之间用分号分隔
        String detail = ex.getBindingResult().getFieldErrors().stream()
                .map(fe -> fe.getField() + " " + fe.getDefaultMessage())
                .collect(Collectors.joining("; "));
        return badRequest(detail.isBlank() ? ErrorCode.VALIDATION_ERROR.getDefaultMessage() : "参数校验失败：" + detail);
    }

    /**
     * 处理请求体缺失、无法读取或不是合法 JSON 的异常。
     *
     * @param ex 请求体不可读异常
     * @return HTTP 400 的统一校验失败响应
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiResponse<Void>> handleNotReadable(HttpMessageNotReadableException ex) {
        return badRequest("请求体缺失或不是合法的 JSON");
    }

    /**
     * 处理缺少必要请求参数（通常是查询参数）的异常。
     *
     * @param ex 缺少请求参数异常，其中包含缺失的参数名
     * @return 提示具体缺失参数名的 HTTP 400 校验失败响应
     */
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ApiResponse<Void>> handleMissingParam(MissingServletRequestParameterException ex) {
        return badRequest("缺少必要的查询参数：" + ex.getParameterName());
    }

    /**
     * 处理 multipart 请求缺少必需请求分部（通常为上传文件字段）的异常。
     *
     * @param ex 缺少请求分部异常，其中包含缺失的分部名
     * @return 提示具体缺失字段名的 HTTP 400 校验失败响应
     */
    @ExceptionHandler(MissingServletRequestPartException.class)
    public ResponseEntity<ApiResponse<Void>> handleMissingPart(MissingServletRequestPartException ex) {
        return badRequest("缺少上传文件字段：" + ex.getRequestPartName());
    }

    /**
     * 处理请求参数无法转换为控制器声明类型的异常。
     *
     * @param ex 参数类型不匹配异常，其中包含参数名
     * @return 提示具体出错参数名的 HTTP 400 校验失败响应
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiResponse<Void>> handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
        return badRequest("参数类型不正确：" + ex.getName());
    }

    /**
     * 处理上传文件超过大小限制的异常，映射为 {@link ErrorCode#FILE_TOO_LARGE}（HTTP 413）。
     *
     * @param ex 上传文件超限异常
     * @return 使用文件过大错误码和默认提示的统一响应
     */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ApiResponse<Void>> handleMaxUploadSize(MaxUploadSizeExceededException ex) {
        // 统一使用“上传文件过大”的业务错误码和默认提示
        ErrorCode errorCode = ErrorCode.FILE_TOO_LARGE;
        return error(errorCode.getHttpStatus().value(), errorCode.getCode(), errorCode.getDefaultMessage());
    }

    /**
     * 处理 multipart 请求格式不合法等文件上传异常。
     *
     * @param ex multipart 处理异常
     * @return HTTP 400 的统一校验失败响应，提示使用 multipart/form-data 上传
     */
    @ExceptionHandler(MultipartException.class)
    public ResponseEntity<ApiResponse<Void>> handleMultipart(MultipartException ex) {
        return badRequest("文件上传请求不合法，请使用 multipart/form-data 上传");
    }

    /**
     * 处理未匹配到控制器或静态资源的请求路径，映射为 {@link ErrorCode#NOT_FOUND}（HTTP 404）。
     *
     * @param ex 未找到资源异常
     * @return 使用接口不存在错误码和默认提示的统一响应
     */
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiResponse<Void>> handleNoResource(NoResourceFoundException ex) {
        // 未知路径统一返回“接口不存在”的业务错误码和默认提示
        ErrorCode errorCode = ErrorCode.NOT_FOUND;
        return error(errorCode.getHttpStatus().value(), errorCode.getCode(), errorCode.getDefaultMessage());
    }

    /**
     * 处理请求路径存在但 HTTP 方法不受支持的异常，映射为
     * {@link ErrorCode#METHOD_NOT_ALLOWED}（HTTP 405）。
     *
     * @param ex 请求方法不受支持异常
     * @return 使用请求方法不支持错误码和默认提示的统一响应
     */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiResponse<Void>> handleMethodNotSupported(HttpRequestMethodNotSupportedException ex) {
        // 统一使用“请求方法不支持”的业务错误码和默认提示
        ErrorCode errorCode = ErrorCode.METHOD_NOT_ALLOWED;
        return error(errorCode.getHttpStatus().value(), errorCode.getCode(), errorCode.getDefaultMessage());
    }

    /**
     * 处理请求的 Content-Type 不受当前接口支持的异常。
     *
     * @param ex 媒体类型不受支持异常
     * @return 映射为 {@link ErrorCode#UNSUPPORTED_MEDIA_TYPE}（HTTP 415）的统一响应
     */
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ApiResponse<Void>> handleMediaTypeNotSupported(HttpMediaTypeNotSupportedException ex) {
        // 统一使用“请求 Content-Type 暂不支持”的业务错误码和默认提示
        ErrorCode errorCode = ErrorCode.UNSUPPORTED_MEDIA_TYPE;
        return error(errorCode.getHttpStatus().value(), errorCode.getCode(), errorCode.getDefaultMessage());
    }

    /**
     * 兜底处理其他未被专门映射的异常。
     *
     * <p>使用 ERROR 级别记录 traceId 与完整异常堆栈；返回给调用方的只有
     * {@link ErrorCode#INTERNAL_ERROR} 的通用提示，避免泄露内部实现信息。</p>
     *
     * @param ex 未被其他处理方法捕获的异常
     * @return 使用服务器内部错误码和默认提示的 HTTP 500 统一响应
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> handleUnexpected(Exception ex) {
        // 日志中带上 traceId 和异常堆栈，便于服务端定位问题
        log.error("未处理异常 traceId={}", TraceContext.getOrCreate(), ex);
        // 对外只返回通用内部错误，不暴露异常细节
        ErrorCode errorCode = ErrorCode.INTERNAL_ERROR;
        return error(errorCode.getHttpStatus().value(), errorCode.getCode(), errorCode.getDefaultMessage());
    }

    /**
     * 以 HTTP 400 和 {@link ErrorCode#VALIDATION_ERROR} 构造参数错误响应。
     *
     * @param message 面向调用方的具体参数错误提示
     * @return HTTP 400 的统一错误响应
     */
    private ResponseEntity<ApiResponse<Void>> badRequest(String message) {
        // 所有参数类错误共用 VALIDATION_ERROR 的业务码和 HTTP 状态
        ErrorCode errorCode = ErrorCode.VALIDATION_ERROR;
        return error(errorCode.getHttpStatus().value(), errorCode.getCode(), message);
    }

    /**
     * 按指定的 HTTP 状态和业务码构造统一错误响应。
     *
     * @param httpStatus HTTP 状态码
     * @param code 业务状态码
     * @param message 面向调用方的错误提示
     * @return 状态码为 httpStatus、响应体为统一错误结构的结果
     */
    private ResponseEntity<ApiResponse<Void>> error(int httpStatus, int code, String message) {
        return ResponseEntity.status(httpStatus).body(ApiResponse.error(code, message));
    }
}
