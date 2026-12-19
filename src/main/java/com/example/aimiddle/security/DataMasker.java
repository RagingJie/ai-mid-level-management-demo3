package com.example.aimiddle.security;

import org.springframework.stereotype.Component;

import java.util.regex.Pattern;

/**
 * 返回结果脱敏规则。所有正则只做文本替换，不保存原始敏感值。
 */
@Component
public class DataMasker {

    // 18 位身份证：保留前 3 后 4
    private static final Pattern ID_CARD = Pattern.compile(
            "(?<![0-9A-Za-z])(\\d{3})\\d{11}(\\d{3}[0-9Xx])(?![0-9A-Za-z])");
    // 大陆手机号：保留前 3 后 4
    private static final Pattern MOBILE = Pattern.compile(
            "(?<!\\d)(1[3-9]\\d)\\d{4}(\\d{4})(?!\\d)");
    // 邮箱：保留用户名首字符与域名
    private static final Pattern EMAIL = Pattern.compile(
            "([A-Za-z0-9._%+-])[A-Za-z0-9._%+-]*@([A-Za-z0-9.-]+\\.[A-Za-z]{2,})");
    // 银行卡：16-19 位纯数字，保留前 4 后 4
    private static final Pattern BANK_CARD = Pattern.compile(
            "(?<!\\d)(\\d{4})\\d{8,11}(\\d{4})(?!\\d)");

    public String maskAll(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        String masked = ID_CARD.matcher(text).replaceAll(match ->
                match.group(1) + "*".repeat(match.group(0).length() - 7) + match.group(2));
        masked = MOBILE.matcher(masked).replaceAll(match ->
                match.group(1) + "****" + match.group(2));
        masked = EMAIL.matcher(masked).replaceAll(match ->
                match.group(1) + "***@" + match.group(2));
        masked = BANK_CARD.matcher(masked).replaceAll(match ->
                match.group(1) + "*".repeat(match.group(0).length() - 8) + match.group(2));
        return masked;
    }

    /**
     * 姓名脱敏：保留首个字符，其余每个字符替换为 *。
     */
    public String maskName(String name) {
        if (name == null || name.isBlank()) {
            return name;
        }
        String trimmed = name.strip();
        int count = trimmed.codePointCount(0, trimmed.length());
        if (count <= 1) {
            return "*";
        }
        int firstEnd = trimmed.offsetByCodePoints(0, 1);
        return trimmed.substring(0, firstEnd) + "*".repeat(count - 1);
    }

    /**
     * 学号脱敏：长度大于 6 时保留前 2 后 2，中间替换为等长 *；短学号保留首尾各 1 位。
     */
    public String maskStudentId(String studentId) {
        if (studentId == null || studentId.isBlank()) {
            return studentId;
        }
        String value = studentId.strip();
        int length = value.length();
        if (length <= 2) {
            return "*".repeat(length);
        }
        if (length <= 6) {
            return value.charAt(0) + "*".repeat(length - 2) + value.charAt(length - 1);
        }
        return value.substring(0, 2) + "*".repeat(length - 4) + value.substring(length - 2);
    }
}
