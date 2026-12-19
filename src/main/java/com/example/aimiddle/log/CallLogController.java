package com.example.aimiddle.log;

import com.example.aimiddle.common.ApiResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 调用日志查询接口的 REST 控制器，对外暴露 GET /api/v1/logs。
 * 只负责接收分页与过滤参数并包装统一响应；参数校验、过滤值规范化和数据库查询都在 {@link CallLogService} 中完成。
 * 查询日志本身不会产生新的调用日志。
 */
@RestController
@RequestMapping("/api/v1/logs")
public class CallLogController {

    /** 调用日志服务：提供分页查询与过滤能力。 */
    private final CallLogService callLogService;

    /**
     * 构造器：由 Spring 注入调用日志服务。
     *
     * @param callLogService 调用日志服务
     */
    public CallLogController(CallLogService callLogService) {
        this.callLogService = callLogService;
    }

    /**
     * 分页查询调用日志，按日志 id 倒序返回（最新的在前）。
     *
     * @param page    页码，从 1 开始，默认 1；小于 1 时由服务层抛出参数校验异常
     * @param size    每页条数，默认 20，取值 1~100；越界时由服务层抛出参数校验异常
     * @param scene   场景过滤（CHAT / RAG_ASK / STUDENT_PROFILE），可选；空白视为不过滤
     * @param status  状态过滤（SUCCESS / BLOCKED / FAILED），可选；空白视为不过滤
     * @param traceId 链路追踪 ID 精确过滤，可选；空白视为不过滤
     * @return 统一响应结构，{@code data} 为分页结果 {@link CallLogPage}；多个过滤条件之间是 AND 关系
     */
    @GetMapping
    public ApiResponse<CallLogPage> list(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String scene,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String traceId) {
        // 分页参数校验、过滤值去空白和查询都在 CallLogService 中完成，这里只包装统一响应
        return ApiResponse.ok(callLogService.query(page, size, scene, status, traceId));
    }
}
