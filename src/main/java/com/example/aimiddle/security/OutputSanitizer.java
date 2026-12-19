package com.example.aimiddle.security;

import org.springframework.stereotype.Component;

/**
 * 统一出口净化：先脱敏 PII，再替换敏感词，确保返回给调用方与写入日志的文本一致。
 */
@Component
public class OutputSanitizer {

    private final SensitiveWordFilter sensitiveWordFilter;
    private final DataMasker dataMasker;

    public OutputSanitizer(SensitiveWordFilter sensitiveWordFilter, DataMasker dataMasker) {
        this.sensitiveWordFilter = sensitiveWordFilter;
        this.dataMasker = dataMasker;
    }

    public String sanitize(String text) {
        if (text == null) {
            return null;
        }
        return sensitiveWordFilter.maskSensitiveWords(dataMasker.maskAll(text));
    }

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

    public String sanitizeAndTruncate(String text, int maxLength) {
        return truncate(sanitize(text), maxLength);
    }
}
