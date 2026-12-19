package com.example.aimiddle.student;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/**
 * 5 条虚构的 Mock 学生数据，用于演示画像查询与脱敏。
 */
@Component
public class StudentMockData {

    private final List<Student> students = List.of(
            new Student("S2025001", "张明远", "初二", "3班",
                    List.of("学习积极", "数学基础薄弱", "作业按时率高")),
            new Student("S2025002", "李思琪", "初二", "3班",
                    List.of("英语优势明显", "课堂发言积极", "注意力需提升")),
            new Student("S2025003", "王浩然", "初三", "1班",
                    List.of("体育特长", "理科基础较好", "阅读训练需加强")),
            new Student("S2025004", "陈雨桐", "初二", "5班",
                    List.of("作文能力突出", "情绪波动较大", "建议加强家校沟通")),
            new Student("S2025005", "赵子涵", "初三", "2班",
                    List.of("学习习惯稳定", "物理兴趣浓厚", "具备竞赛潜力")));

    public Optional<Student> findById(String studentId) {
        return students.stream().filter(student -> student.studentId().equals(studentId)).findFirst();
    }

    public List<Student> all() {
        return students;
    }
}
