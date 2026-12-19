package com.example.aimiddle.rag;

import com.example.aimiddle.config.RagProperties;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link TextChunker} 的单元测试，只验证文本切片行为，不涉及向量化或网络访问。
 *
 * <p>被测对象是真实的切片器：通过真实的 {@link RagProperties} 设置 chunkSize 与 chunkOverlap 后
 * 构造，不使用 Mock、桩或 Spring 容器。覆盖范围：短文本返回单块、null 与纯空白文本返回空列表、
 * 长文本按上限切片并保留配置的重叠字符、换行符归一化且不丢内容、非法配置在构造时被拒绝。</p>
 */
class TextChunkerTest {

    /**
     * 按指定切片长度与重叠字符数构造一个真实的 TextChunker。
     *
     * @param size    单块最大字符数，对应 app.rag.chunk-size
     * @param overlap 相邻块保留的重叠字符数，对应 app.rag.chunk-overlap
     * @return 使用该配置初始化、并已通过参数校验的切片器
     */
    private static TextChunker chunker(int size, int overlap) {
        // 用测试参数填充 RagProperties，再交给 TextChunker 校验并保存。
        RagProperties properties = new RagProperties();
        properties.setChunkSize(size);
        properties.setChunkOverlap(overlap);
        return new TextChunker(properties);
    }

    /**
     * 去掉首尾空白后长度不超过 chunkSize（50）的短文本，应只返回一个切片，
     * 且首尾多余空格会被清理（文本中间的标点与文字保持不变）。
     */
    @Test
    void returnsSingleChunkForShortText() {
        // 输入两侧故意带多余空格；期望结果是去掉两侧空格后的单个元素列表。
        assertEquals(List.of("这是一段短文本。"), chunker(50, 10).split("  这是一段短文本。  "));
    }

    /**
     * null 输入与只含空格、CRLF、制表符的空白输入都应返回空列表，而不是抛异常或产生空白切片。
     */
    @Test
    void returnsEmptyForNullOrBlankText() {
        // null 输入：直接返回空列表。
        assertEquals(List.of(), chunker(50, 10).split(null));
        // 纯空白输入：统一换行并去掉首尾空白后为空，同样返回空列表。
        assertEquals(List.of(), chunker(50, 10).split(" \r\n\t "));
    }

    /**
     * 将同一段话重复 10 次构成长文本，以 chunkSize=60、overlap=12 切片：
     * 应得到多个切片；每块都非空白、长度不超过 60 且是原文的子串；
     * 相邻两块之间，前一块的末尾 12 个字符应等于后一块的开头 12 个字符（重叠保留）。
     */
    @Test
    void splitsLongTextWithinSizeAndKeepsOverlap() {
        // 把一段关于光合作用的科普文字重复 10 次，构造明显超过 60 字的长文本。
        String text = "光合作用是绿色植物利用光能的过程。它把二氧化碳和水转化成有机物并释放氧气。".repeat(10);
        // chunks 是切出的切片列表，期望得到多于一个切片。
        List<String> chunks = chunker(60, 12).split(text);

        assertTrue(chunks.size() > 1);
        // 逐块检查：非空白、长度不超过上限、且内容必须来自原文（不丢字、不造字）。
        for (String chunk : chunks) {
            assertFalse(chunk.isBlank());
            assertTrue(chunk.length() <= 60, "chunk 超长: " + chunk.length());
            assertTrue(text.contains(chunk));
        }
        // 逐对检查相邻切片：前一块末尾 12 个字符应等于后一块开头 12 个字符。
        for (int i = 1; i < chunks.size(); i++) {
            // previous 是前一个切片，current 是紧随其后的当前切片。
            String previous = chunks.get(i - 1);
            String current = chunks.get(i);
            assertEquals(previous.substring(previous.length() - 12), current.substring(0, 12),
                    "相邻切片应保留 12 个字符的重叠");
        }
    }

    /**
     * 原文混用 CRLF（\r\n）与单独的 CR（\r）换行时，切片器应统一转换为 \n；
     * 文本总长小于 chunkSize（500），因此整体作为一个切片且其余内容保持不变。
     */
    @Test
    void normalizesLineEndingsAndKeepsAllContent() {
        // 原始文本共三行，前两处换行分别是 \r\n 与 \r，故意混用两种换行符。
        String text = "第一行内容\r\n第二行内容\r第三行内容";
        // 配置 500 字上限、80 字重叠，整段文本不足一块，只需验证换行归一化。
        List<String> chunks = chunker(500, 80).split(text);
        // 期望三行之间全部变为 \n，文字内容完整保留。
        assertEquals(List.of("第一行内容\n第二行内容\n第三行内容"), chunks);
    }

    /**
     * 非法配置应在构造 TextChunker 时立即抛出 IllegalArgumentException：
     * chunkSize=0 不满足“必须大于 0”；overlap=100 且 chunkSize=100 不满足“overlap 必须小于 chunkSize”。
     */
    @Test
    void rejectsInvalidConfiguration() {
        // 非法配置一：切片大小为 0（必须大于 0）。
        RagProperties tooSmall = new RagProperties();
        tooSmall.setChunkSize(0);
        assertThrows(IllegalArgumentException.class, () -> new TextChunker(tooSmall));

        // 非法配置二：重叠字符数等于切片大小（合法范围是大于等于 0 且严格小于 chunkSize）。
        RagProperties badOverlap = new RagProperties();
        badOverlap.setChunkSize(100);
        badOverlap.setChunkOverlap(100);
        assertThrows(IllegalArgumentException.class, () -> new TextChunker(badOverlap));
    }
}
