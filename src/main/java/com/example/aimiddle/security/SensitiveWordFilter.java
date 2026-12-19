package com.example.aimiddle.security;

import com.example.aimiddle.config.SecurityProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 基于词表的敏感词匹配器，支持英文大小写不敏感。
 */
@Component
public class SensitiveWordFilter {

    private static final Logger log = LoggerFactory.getLogger(SensitiveWordFilter.class);

    private final List<String> words;
    private final Pattern pattern;

    public SensitiveWordFilter(SecurityProperties properties, ResourceLoader resourceLoader) {
        String location = properties.getSensitiveWordFile();
        Resource resource = resourceLoader.getResource(location);
        if (!resource.exists()) {
            throw new IllegalStateException("敏感词词表不存在：" + location);
        }
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(resource.getInputStream(), StandardCharsets.UTF_8))) {
            List<String> loaded = new ArrayList<>();
            String line;
            while ((line = reader.readLine()) != null) {
                String word = line.strip();
                if (!word.isEmpty() && !word.startsWith("#")) {
                    loaded.add(word.toLowerCase(Locale.ROOT));
                }
            }
            this.words = loaded.stream().distinct()
                    .sorted(Comparator.comparingInt(String::length).reversed())
                    .toList();
            if (this.words.isEmpty()) {
                this.pattern = null;
            } else {
                String alternatives = this.words.stream().map(Pattern::quote).collect(Collectors.joining("|"));
                this.pattern = Pattern.compile(alternatives, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
            }
            log.info("敏感词词表加载完成，共 {} 个词", this.words.size());
        } catch (IOException ex) {
            throw new IllegalStateException("读取敏感词词表失败：" + location, ex);
        }
    }

    public List<String> findMatches(String text) {
        if (text == null || text.isEmpty() || pattern == null) {
            return List.of();
        }
        Matcher matcher = pattern.matcher(text);
        LinkedHashSet<String> hits = new LinkedHashSet<>();
        while (matcher.find()) {
            hits.add(matcher.group().toLowerCase(Locale.ROOT));
        }
        return List.copyOf(hits);
    }

    public boolean containsSensitiveWord(String text) {
        return !findMatches(text).isEmpty();
    }

    public String maskSensitiveWords(String text) {
        if (text == null || text.isEmpty() || pattern == null) {
            return text;
        }
        return pattern.matcher(text).replaceAll("***");
    }

    public int wordCount() {
        return words.size();
    }
}
