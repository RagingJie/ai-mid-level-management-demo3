package com.example.aimiddle.security;

import org.springframework.stereotype.Component;

import java.util.regex.Pattern;

/**
 * 返回结果脱敏规则。所有正则只做文本替换，不保存原始敏感值。
 * <p>
 * 内置四类 PII 文本规则（身份证、大陆手机号、邮箱、银行卡），{@link #maskAll(String)} 按固定顺序
 * 依次应用：先 ID_CARD，再 MOBILE、EMAIL，最后 BANK_CARD，后一步处理的是前一步已打码的文本。
 * 此外还提供 {@link #maskName(String)} 与 {@link #maskStudentId(String)} 供结构化字段脱敏使用。
 */
@Component
public class DataMasker {

    /**
     * 18 位身份证号码规则：保留前 3 位和后 4 位，中间 11 位替换为等长 *。
     * <p>
     * 第 1 组是前 3 位，第 2 组是末尾 4 位（3 位数字加 1 位校验位，校验位可为 0-9 或 X/x）；
     * 前后用 (?&lt;![0-9A-Za-z]) 与 (?![0-9A-Za-z]) 环视，要求不紧邻字母或数字，避免误伤更长文本中的片段。
     */
    private static final Pattern ID_CARD = Pattern.compile(
            "(?<![0-9A-Za-z])(\\d{3})\\d{11}(\\d{3}[0-9Xx])(?![0-9A-Za-z])");
    /**
     * 大陆手机号规则：1[3-9] 开头的 11 位号码，保留前 3 位和后 4 位，中间 4 位固定替换为 ****。
     * <p>
     * 第 1 组是号段与前 3 位，第 2 组是后 4 位；前后用 (?&lt;!\d) 与 (?!\d) 保证不紧邻其他数字。
     */
    private static final Pattern MOBILE = Pattern.compile(
            "(?<!\\d)(1[3-9]\\d)\\d{4}(\\d{4})(?!\\d)");
    /**
     * 邮箱规则：保留用户名首字符与完整域名，用户名首字符之后的全部内容统一替换为 ***。
     * <p>
     * 第 1 组是用户名首字符，第 2 组是域名（含后缀）；例如 zhangsan@example.com 会变成 z***@example.com。
     */
    private static final Pattern EMAIL = Pattern.compile(
            "([A-Za-z0-9._%+-])[A-Za-z0-9._%+-]*@([A-Za-z0-9.-]+\\.[A-Za-z]{2,})");
    /**
     * 银行卡规则：16-19 位纯数字卡号，保留前 4 位和后 4 位，中间 8-11 位替换为等长 *。
     * <p>
     * 第 1 组是前 4 位，第 2 组是后 4 位；前后用 (?&lt;!\d) 与 (?!\d) 保证不紧邻其他数字。
     */
    private static final Pattern BANK_CARD = Pattern.compile(
            "(?<!\\d)(\\d{4})\\d{8,11}(\\d{4})(?!\\d)");

    /**
     * 对文本依次应用全部脱敏规则。
     * 处理顺序固定为：ID_CARD（身份证）→ MOBILE（手机号）→ EMAIL（邮箱）→ BANK_CARD（银行卡），
     * 每一步都在上一步已打码的文本上进行。
     *
     * @param text 原始文本，可为 null 或空串
     * @return 脱敏后的文本；输入为 null 或空串时原样返回
     */
    public String maskAll(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        // 当前文本（打码过程中不断被替换）；第一步先处理身份证：保留前 3 后 4，中间 11 位替换为等长 *
        String masked = ID_CARD.matcher(text).replaceAll(match ->
                match.group(1) + "*".repeat(match.group(0).length() - 7) + match.group(2));
        // 第二步处理手机号：保留前 3 位和后 4 位，中间 4 位固定替换为 ****
        masked = MOBILE.matcher(masked).replaceAll(match ->
                match.group(1) + "****" + match.group(2));
        // 第三步处理邮箱：保留用户名首字符与域名，@ 前的其余部分统一替换为 ***
        masked = EMAIL.matcher(masked).replaceAll(match ->
                match.group(1) + "***@" + match.group(2));
        // 第四步处理银行卡：保留前 4 位和后 4 位，中间按实际长度替换为等长 *
        masked = BANK_CARD.matcher(masked).replaceAll(match ->
                match.group(1) + "*".repeat(match.group(0).length() - 8) + match.group(2));
        return masked;
    }

    /**
     * 姓名脱敏：先去掉首尾空白，保留首个字符，其余每个字符替换为 *。
     * 按 Unicode 码点计数，避免把占两个 char 的字符（如部分生僻字、emoji）拆开；只有 1 个字符时返回 "*"。
     *
     * @param name 原始姓名，可为 null 或空白
     * @return 脱敏后的姓名；输入为 null 或空白时原样返回
     */
    public String maskName(String name) {
        if (name == null || name.isBlank()) {
            return name;
        }
        // 去掉首尾空白后的姓名，后续按它计算字符数
        String trimmed = name.strip();
        // 按 Unicode 码点统计字符数，而不是按 UTF-16 的 char 数
        int count = trimmed.codePointCount(0, trimmed.length());
        if (count <= 1) {
            return "*";
        }
        // 第一个码点在字符串中的结束下标，用于只保留首字符
        int firstEnd = trimmed.offsetByCodePoints(0, 1);
        // 保留首个码点，其余每个码点替换为一个 *
        return trimmed.substring(0, firstEnd) + "*".repeat(count - 1);
    }

    /**
     * 学号脱敏：先去掉首尾空白，再按长度处理：长度大于 6 时保留前 2 后 2，中间替换为等长 *；
     * 长度 3-6 时保留首尾各 1 位，中间替换为等长 *；长度不超过 2 时全部替换为 *。
     *
     * @param studentId 原始学号，可为 null 或空白
     * @return 脱敏后的学号；输入为 null 或空白时原样返回
     */
    public String maskStudentId(String studentId) {
        if (studentId == null || studentId.isBlank()) {
            return studentId;
        }
        // 去掉首尾空白后的学号
        String value = studentId.strip();
        // 学号长度（按 UTF-16 char 计数，学号通常为 ASCII 数字或字母）
        int length = value.length();
        if (length <= 2) {
            return "*".repeat(length);
        }
        if (length <= 6) {
            // 3-6 位短学号：保留首尾各 1 位，中间 length-2 位替换为 *
            return value.charAt(0) + "*".repeat(length - 2) + value.charAt(length - 1);
        }
        // 长度大于 6：保留前 2 位和后 2 位，中间 length-4 位替换为 *
        return value.substring(0, 2) + "*".repeat(length - 4) + value.substring(length - 2);
    }
}
