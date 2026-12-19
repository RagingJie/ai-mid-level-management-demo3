package com.example.aimiddle.student;

import java.util.List;

/**
 * 对外返回的学生画像，身份字段已脱敏。
 * 由 StudentProfileService 基于内部原始数据 Student 生成；不包含原始学号和原始姓名。
 *
 * @param studentId 脱敏后的学号
 * @param name      脱敏后的姓名
 * @param grade     年级（保持原值）
 * @param className 班级（保持原值）
 * @param tags      净化后的画像标签
 */
public record StudentProfileView(
        /** 脱敏学号：长度大于 6 时保留前 2 后 2、中间等长 *（如 S2025001 → S2****01）；长度为 3~6 时保留首尾各 1 位，长度不超过 2 时全部替换为 *。 */
        String studentId,
        /** 脱敏姓名：保留首字符，其余每个字符替换为一个 *（如 张明远 → 张**；单字符姓名返回 *）。 */
        String name,
        /** 年级（原样返回，不参与脱敏）。 */
        String grade,
        /** 班级（原样返回，不参与脱敏）。 */
        String className,
        /** 画像标签：逐条经 OutputSanitizer 做过 PII 脱敏和敏感词替换，普通业务文案保持原样。 */
        List<String> tags) {
}
