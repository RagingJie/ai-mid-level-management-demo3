package com.example.aimiddle.security;

import com.example.aimiddle.config.SecurityProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;

import java.util.HashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OutputSanitizerTest {

    private SensitiveWordFilter filter;
    private DataMasker masker;
    private OutputSanitizer sanitizer;

    @BeforeEach
    void setUp() {
        filter = new SensitiveWordFilter(new SecurityProperties(), new DefaultResourceLoader());
        masker = new DataMasker();
        sanitizer = new OutputSanitizer(filter, masker);
    }

    @Test
    void masksPhoneIdCardEmailAndBankCard() {
        String text = "电话13812345678，邮箱zhangsan@example.com，身份证11010119900307123X，银行卡6222021234567890123";
        String masked = masker.maskAll(text);

        assertTrue(masked.contains("138****5678"));
        assertTrue(masked.contains("z***@example.com"));
        assertTrue(masked.contains("110" + "*".repeat(11) + "123X"));
        assertFalse(masked.contains("13812345678"));
        assertFalse(masked.contains("zhangsan@example.com"));
        assertFalse(masked.contains("11010119900307123X"));
        assertFalse(masked.contains("6222021234567890123"));
    }

    @Test
    void masksStudentFields() {
        assertEquals("S2****01", masker.maskStudentId("S2025001"));
        assertEquals("张**", masker.maskName("张明远"));
        assertEquals("*", masker.maskName("张"));
        assertEquals("S**1", masker.maskStudentId("S001"));
    }

    @Test
    void findsAndMasksSensitiveWordsCaseInsensitively() {
        assertEquals(List.of("代考", "作弊"), filter.findMatches("请代考并作弊，作弊不对"));
        assertEquals("请***，不要***。", filter.maskSensitiveWords("请代考，不要作弊。"));
        assertTrue(filter.containsSensitiveWord("帮我代考"));
        assertFalse(filter.containsSensitiveWord("今天天气不错"));
        assertTrue(filter.wordCount() > 10);
    }

    @Test
    void sanitizeCombinesMaskingAndSensitiveWordReplacement() {
        String raw = "联系电话13812345678，邮箱zhangsan@example.com，涉及代考";
        assertEquals("联系电话138****5678，邮箱z***@example.com，涉及***", sanitizer.sanitize(raw));
    }

    @Test
    void truncatesAfterSanitizing() {
        assertEquals("138****5678", sanitizer.sanitizeAndTruncate("13812345678", 11));
        assertEquals("138****5...", sanitizer.sanitizeAndTruncate("13812345678", 8));
        assertEquals("12345...", sanitizer.truncate("1234567890", 5));
        assertEquals("1234567890", sanitizer.truncate("1234567890", 11));
    }
}
