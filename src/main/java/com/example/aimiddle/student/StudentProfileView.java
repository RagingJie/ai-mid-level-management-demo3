package com.example.aimiddle.student;

import java.util.List;

/**
 * 对外返回的学生画像，身份字段已脱敏。
 */
public record StudentProfileView(
        String studentId,
        String name,
        String grade,
        String className,
        List<String> tags) {
}
