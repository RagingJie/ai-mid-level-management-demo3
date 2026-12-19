package com.example.aimiddle.security;

import org.springframework.stereotype.Component;

/**
 * 统一出口净化：先脱敏 PII，再替换敏感词，确保返回给调用方与写入日志的文本一致。
 * <p>
 * 对外回复、RAG 回答与日志摘要都通过本类处理，使净化规则集中在一处；
 * 另外提供按最大长度截断的能力，用于控制日志摘要等场景的文本长度。
 */
@Component
public class OutputSanitizer {

    /** 敏感词过滤器：把文本中命中的敏感词替换为 ***。 */
    private final SensitiveWordFilter sensitiveWordFilter;
    /** PII 脱敏器：对身份证、手机号、邮箱、银行卡等敏感信息打码。 */
    private final DataMasker dataMasker;

    /**
     * 构造出口净化器，注入敏感词过滤器与 PII 脱敏器。
     *
     * @param sensitiveWordFilter 敏感词过滤器
     * @param dataMasker PII 脱敏器
     */
    public OutputSanitizer(SensitiveWordFilter sensitiveWordFilter, DataMasker dataMasker) {
        this.sensitiveWordFilter = sensitiveWordFilter;
        this.dataMasker = dataMasker;
    }

    /**
     * 对文本做出口净化：先用 {@link DataMasker#maskAll(String)} 脱敏 PII，
     * 再用 {@link SensitiveWordFilter#maskSensitiveWords(String)} 把敏感词替换为 ***。
     *
     * @param text 原始文本，可为 null
     * @return 净化后的文本；text 为 null 时返回 null
     */
    public String sanitize(String text) {
        if (text == null) {
            return null;
        }
        // 固定顺序：先做 PII 脱敏，再做敏感词替换
        return sensitiveWordFilter.maskSensitiveWords(dataMasker.maskAll(text));
    }

    /**
     * 按最大长度截断文本，超长时保留前 maxLength 个字符并追加 "..."。
     *
     * @param text 原始文本，可为 null
     * @param maxLength 最大保留字符数（不含追加的省略号）；小于等于 0 时返回空串
     * @return 截断后的文本；text 为 null 时返回 null
     */
    public String truncate(String text, int maxLength) {
        if (text == null) {
            return null;
        }
        if (maxLength <= 0) {
            return "";
        }
        if (text.length() <= maxLength) {
            return text;
        }
        return text.substring(0, maxLength) + "...";
    }

    /**
     * 先净化再截断：先调用 {@link #sanitize(String)} 脱敏并替换敏感词，再调用
     * {@link #truncate(String, int)} 截断到最大长度。
     *
     * @param text 原始文本，可为 null
     * @param maxLength 最大保留字符数（不含追加的省略号）；小于等于 0 时返回空串
     * @return 净化并截断后的文本；text 为 null 时返回 null
     */
    public String sanitizeAndTruncate(String text, int maxLength) {
        return truncate(sanitize(text), maxLength);
    }
}
