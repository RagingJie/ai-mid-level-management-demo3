package com.example.aimiddle.rag;

import com.example.aimiddle.config.RagProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 定长滑动窗口切片：优先在句末标点/换行处截断，相邻块保留配置的重叠字符数。
 */
@Component
public class TextChunker {

    private final int chunkSize;
    private final int overlap;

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

    public List<String> split(String raw) {
        if (raw == null) {
            return List.of();
        }
        String text = raw.replace("\r\n", "\n").replace('\r', '\n').strip();
        if (text.isEmpty()) {
            return List.of();
        }
        int length = text.length();
        if (length <= chunkSize) {
            return List.of(text);
        }

        List<String> chunks = new ArrayList<>();
        int start = 0;
        while (start < length) {
            int hardEnd = Math.min(length, start + chunkSize);
            int end = hardEnd;
            if (hardEnd < length) {
                int minBoundary = start + Math.max(1, (chunkSize * 2) / 3);
                for (int i = hardEnd - 1; i >= minBoundary; i--) {
                    if (isBoundary(text.charAt(i))) {
                        end = i + 1;
                        break;
                    }
                }
            }
            if (end <= start) {
                end = hardEnd;
            }
            String piece = text.substring(start, end).strip();
            if (!piece.isEmpty()) {
                chunks.add(piece);
            }
            if (end >= length) {
                break;
            }
            int nextStart = Math.max(start + 1, end - overlap);
            while (nextStart < length && Character.isWhitespace(text.charAt(nextStart))) {
                nextStart++;
            }
            start = nextStart;
        }
        return chunks;
    }

    private boolean isBoundary(char c) {
        return c == '。' || c == '！' || c == '？' || c == '；' || c == '\n'
                || c == '!' || c == '?' || c == ';';
    }
}
