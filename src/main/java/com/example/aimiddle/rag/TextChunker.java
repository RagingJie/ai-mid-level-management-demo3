package com.example.aimiddle.rag;

import com.example.aimiddle.config.RagProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 定长滑动窗口切片器：优先在句末标点或换行处截断，相邻块保留配置的重叠字符数。
 * 窗口上限 {@code chunkSize} 与重叠数 {@code overlap} 来自 {@code app.rag.chunk-size} 和
 * {@code app.rag.chunk-overlap}（配置默认分别为 500、80）。先统一换行符并去除首尾空白；
 * 文本不超过窗口时整段返回，超过时才逐块截取；在窗口末尾约三分之一内找不到边界时，就按上限硬切。
 */
@Component
public class TextChunker {

    /** 单个切片的最大字符数（按 Java 字符数计），也是每轮滑动窗口的上限。 */
    private final int chunkSize;
    /** 相邻切片计划保留的重叠字符数；实际保留量可能因裁剪和跳过空白而略少。 */
    private final int overlap;

    /**
     * 从 RAG 配置读取切片参数并校验，非法配置会在启动创建组件时直接报错。
     *
     * @param properties RAG 配置，提供正数 chunkSize 和满足范围要求的 chunkOverlap
     * @throws IllegalArgumentException chunkSize 不大于 0，或 overlap 小于 0、overlap 不小于 chunkSize
     */
    public TextChunker(RagProperties properties) {
        if (properties.getChunkSize() <= 0) {
            throw new IllegalArgumentException("app.rag.chunk-size 必须大于 0");
        }
        if (properties.getChunkOverlap() < 0 || properties.getChunkOverlap() >= properties.getChunkSize()) {
            throw new IllegalArgumentException(
                    "app.rag.chunk-overlap 必须大于等于 0 且小于 app.rag.chunk-size");
        }
        this.chunkSize = properties.getChunkSize();
        this.overlap = properties.getChunkOverlap();
    }

    /**
     * 把原文切分成适合向量化的文本片段。
     * 传入 null 或去除空白后为空的文本返回空列表；不超过 {@code chunkSize} 的文本直接作为一个切片返回。
     * 超长文本按窗口滑动：先在窗口末尾约三分之一范围内由后向前寻找句末标点或换行作为截断点，
     * 找到就包含该标点并提前结束本块；找不到就在窗口上限处硬切。下一块从结束位置尝试回退
     * {@code overlap} 个字符以保留上下文重叠，至少前进一个字符，并跳过起始位置的空白；
     * 每块切片会去除首尾空白，空白片段不加入结果，因此实际重叠可能略少于配置值。
     *
     * @param raw 待切分的原始文本，允许为 null
     * @return 按原文阅读顺序排列的切片列表；空输入返回空列表，合法内容不会返回空白切片
     */
    public List<String> split(String raw) {
        if (raw == null) {
            return List.of();
        }
        String text = raw.replace("\r\n", "\n").replace('\r', '\n').strip(); // 统一换行符并去掉整段首尾空白，便于按 \n 识别边界
        if (text.isEmpty()) {
            return List.of();
        }
        int length = text.length(); // 原文（规范化后）的总字符数，使用 Java String 的 UTF-16 计数
        if (length <= chunkSize) {
            return List.of(text);
        }

        List<String> chunks = new ArrayList<>(); // 按顺序收集每次切出的非空片段
        int start = 0; // 当前窗口的起始下标（含）
        while (start < length) {
            int hardEnd = Math.min(length, start + chunkSize); // 当前窗口允许的最大结束下标（不含）
            int end = hardEnd; // 实际结束下标（不含）；找到更近的边界时会替换为提前截断的位置
            if (hardEnd < length) {
                int minBoundary = start + Math.max(1, (chunkSize * 2) / 3); // 边界搜索下界：只检查窗口后约三分之一，避免片段被截得过短
                for (int i = hardEnd - 1; i >= minBoundary; i--) { // 从窗口末尾前一个字符倒序找最近的句末边界
                    if (isBoundary(text.charAt(i))) {
                        end = i + 1; // 边界字符归入当前片段，所以结束下标要加一
                        break;
                    }
                }
            }
            if (end <= start) {
                end = hardEnd; // 兜底：极端情况下至少截到硬上限，保证窗口向前推进
            }
            String piece = text.substring(start, end).strip(); // 当前窗口的原始子串，去掉首尾空白后才是切片
            if (!piece.isEmpty()) {
                chunks.add(piece);
            }
            if (end >= length) {
                break;
            }
            int nextStart = Math.max(start + 1, end - overlap); // 从 end-overlap 处起步尽量保留重叠上下文，同时保证至少前进一个字符
            while (nextStart < length && Character.isWhitespace(text.charAt(nextStart))) {
                nextStart++; // 跳过下一块起始位置的空白，避免切片以换行或空格开头
            }
            start = nextStart;
        }
        return chunks;
    }

    /**
     * 判断一个字符是否可作为优先截断的句末边界。
     * 识别中文句号、感叹号、问号、分号、换行，以及英文感叹号、问号、分号；
     * 不包含英文句点、逗号或冒号。
     *
     * @param c 待判断的单个字符
     * @return 是该切片器认可的边界字符时返回 true，否则返回 false
     */
    private boolean isBoundary(char c) {
        return c == '。' || c == '！' || c == '？' || c == '；' || c == '\n'
                || c == '!' || c == '?' || c == ';';
    }
}
