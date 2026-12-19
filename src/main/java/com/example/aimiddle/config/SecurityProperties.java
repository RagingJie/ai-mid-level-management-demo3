package com.example.aimiddle.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "app.security")
public class SecurityProperties {

    private String sensitiveWordFile = "classpath:sensitive-words.txt";
    private int summaryMaxLength = 500;

    public String getSensitiveWordFile() {
        return sensitiveWordFile;
    }

    public void setSensitiveWordFile(String sensitiveWordFile) {
        this.sensitiveWordFile = sensitiveWordFile;
    }

    public int getSummaryMaxLength() {
        return summaryMaxLength;
    }

    public void setSummaryMaxLength(int summaryMaxLength) {
        this.summaryMaxLength = summaryMaxLength;
    }
}
