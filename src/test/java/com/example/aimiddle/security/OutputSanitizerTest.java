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

/**
 * {@link OutputSanitizer} 及其协作者 {@link DataMasker}、{@link SensitiveWordFilter} 的单元测试。
 *
 * <p>测试直接使用真实对象，不启动 Spring 容器，也不使用 Mock：{@link DataMasker} 负责正则脱敏，
 * {@link SensitiveWordFilter} 使用默认 {@link SecurityProperties} 中配置的词表
 * {@code classpath:sensitive-words.txt}，通过 {@link DefaultResourceLoader} 加载；
 * {@link OutputSanitizer} 则把两者组合起来。覆盖范围：手机号/邮箱/身份证/银行卡脱敏、
 * 学号与姓名脱敏、敏感词查找与替换、先脱敏再替换敏感词的组合净化、以及先净化后截断。</p>
 */
class OutputSanitizerTest {

    /** 真实的敏感词过滤器：在 {@code @BeforeEach} 中用默认词表与类路径资源加载器构造，供脱敏组合与敏感词用例使用。 */
    private SensitiveWordFilter filter;
    /** 真实的脱敏器：负责手机号、邮箱、身份证、银行卡等正则脱敏，以及姓名、学号的格式化脱敏。 */
    private DataMasker masker;
    /** 被测的组合组件：注入上面的 filter 与 masker，对外提供 sanitize 与截断能力。 */
    private OutputSanitizer sanitizer;

    /**
     * 每个测试前创建三个真实协作者：用默认 SecurityProperties（词表 classpath:sensitive-words.txt）
     * 和 DefaultResourceLoader 构造敏感词过滤器，再构造脱敏器，最后把两者注入 OutputSanitizer。
     * 不依赖 Spring 容器或外部服务。
     */
    @BeforeEach
    void setUp() {
        // 加载默认词表并构造真实过滤器；DefaultResourceLoader 用于解析 classpath: 资源。
        filter = new SensitiveWordFilter(new SecurityProperties(), new DefaultResourceLoader());
        // 真实脱敏器无需额外配置。
        masker = new DataMasker();
        // 组合顺序由 OutputSanitizer 内部决定：先脱敏，再替换敏感词。
        sanitizer = new OutputSanitizer(filter, masker);
    }

    /**
     * 一段同时包含手机号、邮箱、18 位身份证（末位为 X）和 19 位银行卡的文本，
     * 经 maskAll 后应得到：手机号 138****5678、邮箱 z***@example.com、
     * 身份证 110 加 11 个星号再加 123X；同时四个原始完整值都不应再出现在结果中。
     * 其中银行卡只断言原值不再出现，未在此用例中逐字校验其掩码形态。
     */
    @Test
    void masksPhoneIdCardEmailAndBankCard() {
        // 原始文本：依次包含手机号、邮箱、18 位身份证和 19 位银行卡。
        String text = "电话13812345678，邮箱zhangsan@example.com，身份证11010119900307123X，银行卡6222021234567890123";
        // masked 是对整段文本依次应用身份证、手机号、邮箱、银行卡规则后的结果。
        String masked = masker.maskAll(text);

        // 手机号保留前 3 后 4，中间为四个星号。
        assertTrue(masked.contains("138****5678"));
        // 邮箱保留用户名首字符与完整域名，用户名其余部分替换为三个星号。
        assertTrue(masked.contains("z***@example.com"));
        // 18 位身份证保留前 3 位与后 4 位（含末位 X），中间 11 位替换为星号。
        assertTrue(masked.contains("110" + "*".repeat(11) + "123X"));
        // 四个原始敏感值都不应残留在脱敏结果中。
        assertFalse(masked.contains("13812345678"));
        assertFalse(masked.contains("zhangsan@example.com"));
        assertFalse(masked.contains("11010119900307123X"));
        assertFalse(masked.contains("6222021234567890123"));
    }

    /**
     * 学号脱敏：长度大于 6 时保留前 2 后 2，中间替换为等长星号，故 S2025001 变为 S2****01；
     * 长度不超过 6 的短学号保留首尾各 1 位，故 S001（4 位）变为 S**1。
     * 姓名脱敏：保留首字、其余每个字符替换为一个星号，故 张明远 变为 张**、单字 张 变为 *。
     */
    @Test
    void masksStudentFields() {
        // 7 位学号：保留前 2 位 S2 与后 2 位 01，中间 4 位变为星号。
        assertEquals("S2****01", masker.maskStudentId("S2025001"));
        // 三字姓名：保留首字“张”，其余两字各替换为一个星号。
        assertEquals("张**", masker.maskName("张明远"));
        // 单字姓名特殊处理：直接返回一个星号，不保留原字。
        assertEquals("*", masker.maskName("张"));
        // 4 位短学号：保留首尾各 1 位，中间两位变为星号。
        assertEquals("S**1", masker.maskStudentId("S001"));
    }

    /**
     * 敏感词过滤器的查找、替换、包含判断与词表加载都应正常：
     * findMatches 按出现顺序去重返回命中的词（重复出现的“作弊”只返回一次），
     * maskSensitiveWords 把每个命中词替换为三个星号，containsSensitiveWord 给出布尔判断，
     * 默认词表加载的词数大于 10。过滤器实现支持英文大小写不敏感匹配，本用例的断言文本为中文。
     */
    @Test
    void findsAndMasksSensitiveWordsCaseInsensitively() {
        // 原文中“代考”出现一次、“作弊”出现两次；结果按首次出现顺序去重为两项。
        assertEquals(List.of("代考", "作弊"), filter.findMatches("请代考并作弊，作弊不对"));
        // 每个命中的敏感词整体替换为 ***，其余文字与标点原样保留。
        assertEquals("请***，不要***。", filter.maskSensitiveWords("请代考，不要作弊。"));
        // 含敏感词时返回 true，不含时返回 false。
        assertTrue(filter.containsSensitiveWord("帮我代考"));
        assertFalse(filter.containsSensitiveWord("今天天气不错"));
        // 默认词表应已加载到一定数量的敏感词，确保上面对查找/替换的验证不是空词表下的偶然结果。
        assertTrue(filter.wordCount() > 10);
    }

    /**
     * sanitize 应把脱敏与敏感词替换组合起来：先对手机号、邮箱脱敏，
     * 再把敏感词“代考”替换为 ***，普通文字与标点保持不变。
     */
    @Test
    void sanitizeCombinesMaskingAndSensitiveWordReplacement() {
        // raw 是同时包含手机号、邮箱和敏感词的原始输出文本。
        String raw = "联系电话13812345678，邮箱zhangsan@example.com，涉及代考";
        // 期望结果：手机号和邮箱按 DataMasker 规则脱敏，“代考”按 SensitiveWordFilter 规则替换为 ***。
        assertEquals("联系电话138****5678，邮箱z***@example.com，涉及***", sanitizer.sanitize(raw));
    }

    /**
     * 截断相关行为：sanitizeAndTruncate 先净化再截断，
     * 脱敏结果长度（11）恰好等于上限时原样返回，上限为 8 时取前 8 个字符并追加“...”；
     * truncate 只截断不脱敏，超过上限时截取前 maxLength 个字符并追加“...”，
     * 上限不小于原文长度时原样返回。
     */
    @Test
    void truncatesAfterSanitizing() {
        // 手机号脱敏后正好是 11 个字符，恰好等于上限 11，因此不截断、也不追加省略号。
        assertEquals("138****5678", sanitizer.sanitizeAndTruncate("13812345678", 11));
        // 上限 8 小于脱敏结果的 11 个字符：取前 8 个字符“138****5”，再追加三个点。
        assertEquals("138****5...", sanitizer.sanitizeAndTruncate("13812345678", 8));
        // truncate 不做脱敏：10 个字符的上限为 5 时，取前 5 个字符并追加三个点。
        assertEquals("12345...", sanitizer.truncate("1234567890", 5));
        // 上限 11 不小于原文的 10 个字符：原样返回，不追加省略号。
        assertEquals("1234567890", sanitizer.truncate("1234567890", 11));
    }
}
