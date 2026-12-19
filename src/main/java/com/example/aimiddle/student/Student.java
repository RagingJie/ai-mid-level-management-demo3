package com.example.aimiddle.student;

import java.util.List;

/**
 * 仅用于内部模拟的原始学生数据，绝不会直接返回给调用方。
 */
public record Student(
        String studentId,
        String name,
        String grade,
        String className,
        List<String> tags) {
}
