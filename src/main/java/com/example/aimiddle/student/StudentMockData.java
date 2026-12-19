package com.example.aimiddle.student;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/**
 * 5 条虚构的 Mock 学生数据，用于演示画像查询与脱敏。
 * 数据全部硬编码在内存中（不可变 List），不访问数据库或外部服务，也不调用 AI 底座；
 * 这里保存的是未脱敏的原始学号与姓名，仅供内部查询使用，绝不直接对外返回。
 */
@Component
public class StudentMockData {

    /** 内存中的 5 条虚构学生记录（不可变 List，学号不重复）；包含未脱敏的原始学号与姓名，仅限内部使用。 */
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

    /**
     * 按原始学号精确查找学生（学号唯一）。
     *
     * @param studentId 原始学号，例如 S2025001
     * @return 找到时返回包含该学生的 Optional，找不到时返回空 Optional
     */
    public Optional<Student> findById(String studentId) {
        // 遍历内存列表按学号匹配，找到第一条即返回，因此不会暴露原始数据列表本身
        return students.stream().filter(student -> student.studentId().equals(studentId)).findFirst();
    }

    /**
     * 返回全部 Mock 学生数据，供内部演示或测试使用。
     *
     * @return 包含 5 条虚构学生记录的不可变列表（含未脱敏字段，不要直接对外返回）
     */
    public List<Student> all() {
        return students;
    }
}
