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
 * <p>
 * 启动时从 app.security.sensitive-word-file 指定的资源读取词表：每行一个词，
 * 空行与以 # 开头的注释行被忽略，词条去掉首尾空白、转小写并去重，再按长度从长到短排序，
 * 最后把全部词条用 Pattern.quote 转义后以 | 拼成一个正则，并开启 CASE_INSENSITIVE 与 UNICODE_CASE。
 * 因此匹配和替换对英文大小写不敏感；同一位置能命中多个词时，优先匹配排在前面（更长）的词。
 * 词表为空时 pattern 为 null，findMatches 返回空列表、maskSensitiveWords 原样返回文本，不会报错。
 */
@Component
public class SensitiveWordFilter {

    /** 日志记录器：只输出词表加载的条数，不输出具体词条内容。 */
    private static final Logger log = LoggerFactory.getLogger(SensitiveWordFilter.class);

    /** 去重并按长度从长到短排序后的敏感词列表（已转小写），wordCount() 返回它的元素个数。 */
    private final List<String> words;
    /** 由全部词条拼成的预编译正则；词表为空时为 null，表示不做任何匹配或替换。 */
    private final Pattern pattern;

    /**
     * 读取并编译敏感词词表。
     * 每行一个词条，忽略空行与 # 开头的注释行；词条 strip 后转小写、去重并按长度降序排列。
     *
     * @param properties 安全配置，提供词表资源位置 sensitiveWordFile
     * @param resourceLoader Spring 资源加载器，支持 classpath:、file: 等位置前缀
     * @throws IllegalStateException 词表资源不存在或读取过程发生 IO 异常时抛出，使应用启动失败
     */
    public SensitiveWordFilter(SecurityProperties properties, ResourceLoader resourceLoader) {
        // 词表资源位置，来自 app.security.sensitive-word-file（默认 classpath:sensitive-words.txt）
        String location = properties.getSensitiveWordFile();
        // 按位置前缀解析出的 Spring Resource 对象
        Resource resource = resourceLoader.getResource(location);
        if (!resource.exists()) {
            throw new IllegalStateException("敏感词词表不存在：" + location);
        }
        // 以 UTF-8 逐行读取词表；try-with-resources 保证输入流自动关闭
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(resource.getInputStream(), StandardCharsets.UTF_8))) {
            // 从词表逐行读出的原始词条（尚未去重、排序和转小写）
            List<String> loaded = new ArrayList<>();
            // 当前读取到的一行文本；readLine 返回 null 表示文件读完
            String line;
            while ((line = reader.readLine()) != null) {
                // 去掉当前行首尾空白后的候选词条
                String word = line.strip();
                if (!word.isEmpty() && !word.startsWith("#")) {
                    // 用 Locale.ROOT 转小写，避免受运行环境默认语言影响
                    loaded.add(word.toLowerCase(Locale.ROOT));
                }
            }
            // 去重后按词长从长到短排序并冻结为不可变列表：同一位置有多个候选时优先命中更长的词
            this.words = loaded.stream().distinct()
                    .sorted(Comparator.comparingInt(String::length).reversed())
                    .toList();
            if (this.words.isEmpty()) {
                // 空词表：不编译正则，后续方法都按“无敏感词”处理
                this.pattern = null;
            } else {
                // 每个词先用 Pattern.quote 转成字面量，再用 | 拼成“或”分支，防止词中的正则元字符生效
                String alternatives = this.words.stream().map(Pattern::quote).collect(Collectors.joining("|"));
                // 预编译合并正则：CASE_INSENSITIVE + UNICODE_CASE 让匹配不区分大小写
                this.pattern = Pattern.compile(alternatives, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
            }
            log.info("敏感词词表加载完成，共 {} 个词", this.words.size());
        } catch (IOException ex) {
            throw new IllegalStateException("读取敏感词词表失败：" + location, ex);
        }
    }

    /**
     * 找出文本中命中的全部敏感词。
     * 匹配不区分英文大小写，返回值统一为小写；同一词在文本中多次出现只返回一次，顺序按首次出现位置排列。
     *
     * @param text 待检测文本，可为 null 或空串
     * @return 命中的敏感词列表（小写、去重、保持首次命中顺序）；没有词表或未命中时返回空列表
     */
    public List<String> findMatches(String text) {
        if (text == null || text.isEmpty() || pattern == null) {
            return List.of();
        }
        // 用预编译的合并正则扫描输入文本
        Matcher matcher = pattern.matcher(text);
        // LinkedHashSet 既去重又保留首次命中的先后顺序
        LinkedHashSet<String> hits = new LinkedHashSet<>();
        while (matcher.find()) {
            // 统一转小写后收集，保证大小写不同的同一词只算一次
            hits.add(matcher.group().toLowerCase(Locale.ROOT));
        }
        // 返回不可变副本，避免调用方修改内部集合
        return List.copyOf(hits);
    }

    /**
     * 判断文本中是否包含至少一个敏感词。
     *
     * @param text 待检测文本，可为 null 或空串
     * @return 命中任一敏感词返回 true，否则返回 false
     */
    public boolean containsSensitiveWord(String text) {
        return !findMatches(text).isEmpty();
    }

    /**
     * 把文本中所有命中的敏感词替换为 ***。
     * 匹配规则与 findMatches 一致；输入为 null、空串或词表为空时原样返回。
     *
     * @param text 待处理文本，可为 null
     * @return 替换后的文本；无需处理时返回原文本
     */
    public String maskSensitiveWords(String text) {
        if (text == null || text.isEmpty() || pattern == null) {
            return text;
        }
        // 用合并正则一次性把所有命中片段替换为固定掩码 ***
        return pattern.matcher(text).replaceAll("***");
    }

    /**
     * 返回当前加载的敏感词数量（去重后）。
     *
     * @return 词表去重后的词条数
     */
    public int wordCount() {
        return words.size();
    }
}
