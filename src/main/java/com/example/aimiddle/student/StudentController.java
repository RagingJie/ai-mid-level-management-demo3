package com.example.aimiddle.student;

import com.example.aimiddle.common.ApiResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/students")
public class StudentController {

    private final StudentProfileService studentProfileService;

    public StudentController(StudentProfileService studentProfileService) {
        this.studentProfileService = studentProfileService;
    }

    @GetMapping("/{studentId}/profile")
    public ApiResponse<StudentProfileView> profile(@PathVariable String studentId) {
        return ApiResponse.ok(studentProfileService.getProfile(studentId));
    }
}
