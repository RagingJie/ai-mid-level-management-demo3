package com.example.aimiddle.rag;

import java.util.Locale;

/**
 * 本地确定性向量化：字符 1/2/3-gram 特征哈希到固定维度，再做 L2 归一化。
 * 不依赖外部服务，适合原型演示与自动化测试；语义能力有限。
 */
public class LocalHashingEmbeddingProvider implements EmbeddingProvider {

    private static final int MIN_DIMENSIONS = 16;
    private static final int MAX_DIMENSIONS = 65536;

    private final int dimensions;

    public LocalHashingEmbeddingProvider(int dimensions) {
        if (dimensions < MIN_DIMENSIONS || dimensions > MAX_DIMENSIONS
                || Integer.bitCount(dimensions) != 1) {
            throw new IllegalArgumentException(
                    "本地向量维度必须是 " + MIN_DIMENSIONS + " 到 " + MAX_DIMENSIONS + " 之间的 2 的幂");
        }
        this.dimensions = dimensions;
    }

    @Override
    public String name() {
        return "local-hashing";
    }

    @Override
    public float[] embed(String text) {
        float[] vector = new float[dimensions];
        if (text == null) {
            return vector;
        }
        String cleaned = text.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
        if (cleaned.isEmpty()) {
            return vector;
        }

        for (int n = 1; n <= 3; n++) {
            if (cleaned.length() < n) {
                continue;
            }
            float weight = n == 1 ? 0.5f : 1.0f;
            for (int i = 0; i + n <= cleaned.length(); i++) {
                String gram = cleaned.substring(i, i + n);
                long hash = fnv1a64(gram);
                int bucket = (int) (hash & (dimensions - 1));
                float sign = (hash >>> 63) == 0 ? 1.0f : -1.0f;
                vector[bucket] += sign * weight;
            }
        }

        double squaredNorm = 0.0;
        for (float value : vector) {
            squaredNorm += (double) value * value;
        }
        double norm = Math.sqrt(squaredNorm);
        if (norm > 0) {
            for (int i = 0; i < dimensions; i++) {
                vector[i] = (float) (vector[i] / norm);
            }
        }
        return vector;
    }

    public int dimensions() {
        return dimensions;
    }

    private static long fnv1a64(String value) {
        long hash = 0xcbf29ce484222325L;
        for (int i = 0; i < value.length(); i++) {
            hash ^= (value.charAt(i) & 0xFFFF);
            hash *= 0x100000001b3L;
        }
        return hash;
    }
}
