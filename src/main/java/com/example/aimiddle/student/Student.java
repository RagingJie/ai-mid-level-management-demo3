package com.example.aimiddle.student;

import java.util.List;

/**
 * 仅用于内部模拟的原始学生数据，绝不会直接返回给调用方。
 * 其中学号与姓名都是未脱敏的原始值，必须由 StudentProfileService 转换成
 * {@link StudentProfileView}（学号、姓名脱敏，标签净化）后才对外返回。
 *
 * @param studentId 原始学号（未脱敏），例如 S2025001
 * @param name      原始姓名（未脱敏），例如 张明远
 * @param grade     年级，例如 初二
 * @param className 班级，例如 3班
 * @param tags      学生画像标签原文，对外返回前需逐条经 OutputSanitizer 净化
 */
public record Student(
        /** 原始学号（未脱敏，仅内部使用）；对外需经 DataMasker.maskStudentId，如 S2025001 → S2****01。 */
        String studentId,
        /** 原始姓名（未脱敏，仅内部使用）；对外需经 DataMasker.maskName，如 张明远 → 张**。 */
        String name,
        /** 年级（保持原值返回），例如 初二。 */
        String grade,
        /** 班级（保持原值返回），例如 3班。 */
        String className,
        /** 画像标签原文；对外返回前会逐条做 PII 脱敏和敏感词替换，普通业务文案保持不变。 */
        List<String> tags) {
}
