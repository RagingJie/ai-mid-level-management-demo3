package com.example.aimiddle.rag;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LocalHashingEmbeddingProviderTest {

    @Test
    void embeddingIsDeterministicAndL2Normalized() {
        LocalHashingEmbeddingProvider provider = new LocalHashingEmbeddingProvider(512);
        float[] first = provider.embed("光合作用释放氧气");
        float[] second = provider.embed("光合作用释放氧气");

        assertEquals(512, first.length);
        assertArrayEquals(first, second);
        double squaredNorm = 0.0;
        for (float value : first) {
            squaredNorm += (double) value * value;
        }
        assertEquals(1.0, Math.sqrt(squaredNorm), 0.0001);
        assertEquals("local-hashing", provider.name());
    }

    @Test
    void relatedTextIsCloserThanUnrelatedText() {
        LocalHashingEmbeddingProvider provider = new LocalHashingEmbeddingProvider(512);
        float[] query = provider.embed("牛顿第一定律的内容是什么");
        float[] related = provider.embed("牛顿第一定律指出，一切物体在不受外力作用时，总保持静止或匀速直线运动状态。");
        float[] unrelated = provider.embed("光合作用是绿色植物利用光能合成有机物并释放氧气的过程。");

        double relatedScore = cosine(query, related);
        double unrelatedScore = cosine(query, unrelated);
        assertTrue(relatedScore > unrelatedScore,
                "相关文本相似度应高于无关文本: related=" + relatedScore + ", unrelated=" + unrelatedScore);
        assertTrue(relatedScore > 0.1, "相关文本相似度应明显大于 0: " + relatedScore);
    }

    @Test
    void blankTextProducesZeroVector() {
        float[] vector = new LocalHashingEmbeddingProvider(64).embed(" \n\t ");
        assertEquals(64, vector.length);
        for (float value : vector) {
            assertEquals(0.0f, value);
        }
    }

    @Test
    void rejectsInvalidDimensions() {
        assertThrows(IllegalArgumentException.class, () -> new LocalHashingEmbeddingProvider(0));
        assertThrows(IllegalArgumentException.class, () -> new LocalHashingEmbeddingProvider(8));
        assertThrows(IllegalArgumentException.class, () -> new LocalHashingEmbeddingProvider(500));
    }

    private double cosine(float[] left, float[] right) {
        double dot = 0.0;
        double leftNorm = 0.0;
        double rightNorm = 0.0;
        for (int i = 0; i < left.length; i++) {
            dot += (double) left[i] * right[i];
            leftNorm += (double) left[i] * left[i];
            rightNorm += (double) right[i] * right[i];
        }
        return dot / (Math.sqrt(leftNorm) * Math.sqrt(rightNorm));
    }
}
