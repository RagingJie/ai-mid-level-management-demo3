package com.example.aimiddle.student;

import com.example.aimiddle.common.ApiResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 学生画像接口的 REST 控制器，对外暴露 GET /api/v1/students/{studentId}/profile。
 * 只负责从路径中取出学号并包装统一响应；查找学生、脱敏与写调用日志由 {@link StudentProfileService} 完成。
 */
@RestController
@RequestMapping("/api/v1/students")
public class StudentController {

    /** 学生画像服务：按学号查询 Mock 学生并返回脱敏后的画像。 */
    private final StudentProfileService studentProfileService;

    /**
     * 构造器：由 Spring 注入学生画像服务。
     *
     * @param studentProfileService 学生画像服务
     */
    public StudentController(StudentProfileService studentProfileService) {
        this.studentProfileService = studentProfileService;
    }

    /**
     * 查询指定学生的画像。
     *
     * @param studentId 路径中的学生原始学号（如 S2025001）；不合法时由服务层按参数校验错误处理
     * @return 统一响应结构，{@code data} 为脱敏后的画像 {@link StudentProfileView}；学生不存在时由服务层抛出异常，由全局异常处理器转为错误响应
     */
    @GetMapping("/{studentId}/profile")
    public ApiResponse<StudentProfileView> profile(@PathVariable String studentId) {
        // 查询、学号/姓名脱敏与标签净化都在 StudentProfileService 中完成，这里只包装统一响应
        return ApiResponse.ok(studentProfileService.getProfile(studentId));
    }
}
