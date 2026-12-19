package com.example.aimiddle.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 安全相关配置属性，绑定配置前缀 {@code app.security}。
 *
 * <p>包含敏感词词表资源位置和调用日志摘要的最大长度；未在外部配置覆盖时使用字段默认值。</p>
 */
@Component
@ConfigurationProperties(prefix = "app.security")
public class SecurityProperties {

    /** 敏感词词表的 Spring Resource 位置，启动时由 SensitiveWordFilter 加载，默认 classpath:sensitive-words.txt。 */
    private String sensitiveWordFile = "classpath:sensitive-words.txt";
    /** 调用日志摘要脱敏后保留的最大字符数，超出时截断并追加省略号，默认 500。 */
    private int summaryMaxLength = 500;

    /**
     * 获取敏感词词表资源位置。
     *
     * @return 敏感词词表位置，默认 classpath:sensitive-words.txt
     */
    public String getSensitiveWordFile() {
        return sensitiveWordFile;
    }

    /**
     * 设置敏感词词表资源位置。
     *
     * @param sensitiveWordFile 敏感词词表的 Spring Resource 路径
     */
    public void setSensitiveWordFile(String sensitiveWordFile) {
        this.sensitiveWordFile = sensitiveWordFile;
    }

    /**
     * 获取调用日志摘要的最大字符数。
     *
     * @return 摘要最大字符数，默认 500
     */
    public int getSummaryMaxLength() {
        return summaryMaxLength;
    }

    /**
     * 设置调用日志摘要的最大字符数。
     *
     * @param summaryMaxLength 摘要最大字符数
     */
    public void setSummaryMaxLength(int summaryMaxLength) {
        this.summaryMaxLength = summaryMaxLength;
    }
}
