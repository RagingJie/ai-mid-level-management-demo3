package com.example.aimiddle.rag;

import com.example.aimiddle.config.RagProperties;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TextChunkerTest {

    private static TextChunker chunker(int size, int overlap) {
        RagProperties properties = new RagProperties();
        properties.setChunkSize(size);
        properties.setChunkOverlap(overlap);
        return new TextChunker(properties);
    }

    @Test
    void returnsSingleChunkForShortText() {
        assertEquals(List.of("这是一段短文本。"), chunker(50, 10).split("  这是一段短文本。  "));
    }

    @Test
    void returnsEmptyForNullOrBlankText() {
        assertEquals(List.of(), chunker(50, 10).split(null));
        assertEquals(List.of(), chunker(50, 10).split(" \r\n\t "));
    }

    @Test
    void splitsLongTextWithinSizeAndKeepsOverlap() {
        String text = "光合作用是绿色植物利用光能的过程。它把二氧化碳和水转化成有机物并释放氧气。".repeat(10);
        List<String> chunks = chunker(60, 12).split(text);

        assertTrue(chunks.size() > 1);
        for (String chunk : chunks) {
            assertFalse(chunk.isBlank());
            assertTrue(chunk.length() <= 60, "chunk 超长: " + chunk.length());
            assertTrue(text.contains(chunk));
        }
        for (int i = 1; i < chunks.size(); i++) {
            String previous = chunks.get(i - 1);
            String current = chunks.get(i);
            assertEquals(previous.substring(previous.length() - 12), current.substring(0, 12),
                    "相邻切片应保留 12 个字符的重叠");
        }
    }

    @Test
    void normalizesLineEndingsAndKeepsAllContent() {
        String text = "第一行内容\r\n第二行内容\r第三行内容";
        List<String> chunks = chunker(500, 80).split(text);
        assertEquals(List.of("第一行内容\n第二行内容\n第三行内容"), chunks);
    }

    @Test
    void rejectsInvalidConfiguration() {
        RagProperties tooSmall = new RagProperties();
        tooSmall.setChunkSize(0);
        assertThrows(IllegalArgumentException.class, () -> new TextChunker(tooSmall));

        RagProperties badOverlap = new RagProperties();
        badOverlap.setChunkSize(100);
        badOverlap.setChunkOverlap(100);
        assertThrows(IllegalArgumentException.class, () -> new TextChunker(badOverlap));
    }
}
