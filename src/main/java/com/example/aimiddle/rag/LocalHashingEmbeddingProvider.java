package com.example.aimiddle.rag;

import java.util.Locale;

/**
 * 本地确定性向量化：把文本转为小写、去掉非字母数字后，提取字符 1/2/3-gram 特征，
 * 用 FNV-1a 64 位哈希映射到固定维度的桶中，再做有符号的 L2 归一化。
 * 哈希值的低位选桶、最高位决定正负号，可减少不同特征在桶冲突时的偏差；
 * 1-gram 权重为 0.5，2/3-gram 权重为 1.0。同一文本总会得到同一向量。
 * 不依赖外部服务，适合原型演示与自动化测试；它只捕捉字面片段重合，语义理解能力有限。
 */
public class LocalHashingEmbeddingProvider implements EmbeddingProvider {

    /** 允许的最小输出维度；最终维度还必须满足是 2 的幂。 */
    private static final int MIN_DIMENSIONS = 16;
    /** 允许的最大向量维度，避免配置过大的数组造成内存消耗。 */
    private static final int MAX_DIMENSIONS = 65536;

    /** 输出向量的维度，也是哈希桶数量；必须为 16 到 65536 之间的 2 的幂。 */
    private final int dimensions;

    /**
     * 创建本地哈希向量化器，并校验配置维度。
     *
     * @param dimensions 输出向量维度；用 {@code hash & (dimensions - 1)} 选桶，因此必须为 2 的幂
     * @throws IllegalArgumentException 维度不在 16 到 65536 之间，或不是 2 的幂
     */
    public LocalHashingEmbeddingProvider(int dimensions) {
        if (dimensions < MIN_DIMENSIONS || dimensions > MAX_DIMENSIONS
                || Integer.bitCount(dimensions) != 1) {
            throw new IllegalArgumentException(
                    "本地向量维度必须是 " + MIN_DIMENSIONS + " 到 " + MAX_DIMENSIONS + " 之间的 2 的幂");
        }
        this.dimensions = dimensions;
    }

    /**
     * 返回本地哈希实现的名称，用于区分当前使用的向量化提供方。
     *
     * @return 固定名称 {@code local-hashing}
     */
    @Override
    public String name() {
        return "local-hashing";
    }

    /**
     * 将输入文本编码为有符号特征哈希向量。
     * 先转小写并移除非字母、非数字字符（包括空白和标点），再提取字符 1/2/3-gram 累加到向量桶；
     * null 或清理后为空的文本没有可用特征，返回全零向量。
     *
     * @param text 待编码的切片或查询文本，允许为 null
     * @return 长度为 {@link #dimensions} 的向量；有非零分量时已做 L2 归一化，否则全为零
     */
    @Override
    public float[] embed(String text) {
        float[] vector = new float[dimensions]; // 固定长度的累加桶，初始全为 0
        if (text == null) {
            return vector;
        }
        String cleaned = text.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", ""); // 小写并只保留 Unicode 字母和数字，减少标点与大小写干扰
        if (cleaned.isEmpty()) {
            return vector;
        }

        for (int n = 1; n <= 3; n++) { // n 是字符 n-gram 的长度，依次处理 1、2、3-gram
            if (cleaned.length() < n) {
                continue;
            }
            float weight = n == 1 ? 0.5f : 1.0f; // 单字权重较低，二字、三字片段权重相同
            for (int i = 0; i + n <= cleaned.length(); i++) {
                String gram = cleaned.substring(i, i + n); // 当前长度为 n 的连续字符特征
                long hash = fnv1a64(gram); // 特征的 64 位哈希指纹
                int bucket = (int) (hash & (dimensions - 1)); // 低位直接映射到一个桶；维度为 2 的幂，可用位与代替取模
                float sign = (hash >>> 63) == 0 ? 1.0f : -1.0f; // 最高位决定累加方向，属于有符号特征哈希
                vector[bucket] += sign * weight;
            }
        }

        double squaredNorm = 0.0; // 各分量平方和，用 double 降低求和时的精度损失
        for (float value : vector) {
            squaredNorm += (double) value * value;
        }
        double norm = Math.sqrt(squaredNorm); // 向量的 L2 范数（欧几里得长度）
        if (norm > 0) {
            for (int i = 0; i < dimensions; i++) {
                vector[i] = (float) (vector[i] / norm);
            }
        }
        return vector;
    }

    /**
     * 返回当前实现生成的向量维度，便于核对配置与已入库向量是否一致。
     *
     * @return 配置的向量维度；{@link #embed(String)} 返回的数组长度与此一致
     */
    public int dimensions() {
        return dimensions;
    }

    /**
     * 计算字符串的 FNV-1a 64 位哈希，用于把字符特征稳定地映射到向量桶和符号位。
     * 此处逐个取 Java 字符的低 16 位参与异或与乘法；{@code long} 溢出按 Java 规则回绕。
     *
     * @param value 已清理的文本中的字符片段（n-gram）
     * @return 64 位哈希值，同一输入始终相同
     */
    private static long fnv1a64(String value) {
        long hash = 0xcbf29ce484222325L; // FNV-1a 64 位偏移基准值
        for (int i = 0; i < value.length(); i++) {
            hash ^= (value.charAt(i) & 0xFFFF); // 先与当前字符的低 16 位异或
            hash *= 0x100000001b3L; // 再乘以 FNV-1a 64 位质数，长整型自然溢出回绕
        }
        return hash;
    }
}
