package com.example.aimiddle.rag;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link LocalHashingEmbeddingProvider} 的单元测试。
 *
 * <p>被测对象是纯本地的哈希向量化实现：把文本的字符 1/2/3-gram 特征哈希到固定维度，再做 L2 归一化。
 * 测试不使用任何桩、Mock 或网络服务，而是直接以不同维度构造真实实例。
 * 覆盖范围：同一文本的向量确定且 L2 范数为 1、相关文本比无关文本更相似、空白文本得到零向量、
 * 非法维度在构造时被拒绝。由于哈希向量只反映字面特征，这里的相似度比较是粗略的行为验证。</p>
 */
class LocalHashingEmbeddingProviderTest {

    /**
     * 同一文本连续向量化两次应得到完全相同的向量（确定性），长度等于构造时指定的 512 维，
     * 各分量平方和开方后的 L2 范数为 1，且 provider 名称为 local-hashing。
     */
    @Test
    void embeddingIsDeterministicAndL2Normalized() {
        // 构造 512 维的本地向量化器。
        LocalHashingEmbeddingProvider provider = new LocalHashingEmbeddingProvider(512);
        // first 与 second 是同一文本连续两次向量化的结果，用来检验输出是否可复现。
        float[] first = provider.embed("光合作用释放氧气");
        float[] second = provider.embed("光合作用释放氧气");

        assertEquals(512, first.length);
        assertArrayEquals(first, second);
        // squaredNorm 累加向量各分量的平方，用来手工计算 L2 范数并验证归一化。
        double squaredNorm = 0.0;
        // 逐维累加平方值，不依赖向量化器内部的归一化结果。
        for (float value : first) {
            squaredNorm += (double) value * value;
        }
        assertEquals(1.0, Math.sqrt(squaredNorm), 0.0001);
        assertEquals("local-hashing", provider.name());
    }

    /**
     * 同一主题的查询句与相关句，其余弦相似度应高于查询句与无关主题句子的相似度，
     * 且相关句的相似度应大于 0.1（说明哈希特征确实捕捉到了字面重叠，而非全为 0）。
     */
    @Test
    void relatedTextIsCloserThanUnrelatedText() {
        // 三个向量都在同一个 512 维空间内生成，才能彼此比较余弦相似度。
        LocalHashingEmbeddingProvider provider = new LocalHashingEmbeddingProvider(512);
        // query 是查询句，主题为牛顿第一定律。
        float[] query = provider.embed("牛顿第一定律的内容是什么");
        // related 是与查询句同属牛顿第一定律主题的相关文本。
        float[] related = provider.embed("牛顿第一定律指出，一切物体在不受外力作用时，总保持静止或匀速直线运动状态。");
        // unrelated 是谈论光合作用的无关文本，用来提供对照。
        float[] unrelated = provider.embed("光合作用是绿色植物利用光能合成有机物并释放氧气的过程。");

        // relatedScore / unrelatedScore 分别是查询句与相关句、无关句的余弦相似度。
        double relatedScore = cosine(query, related);
        double unrelatedScore = cosine(query, unrelated);
        assertTrue(relatedScore > unrelatedScore,
                "相关文本相似度应高于无关文本: related=" + relatedScore + ", unrelated=" + unrelatedScore);
        assertTrue(relatedScore > 0.1, "相关文本相似度应明显大于 0: " + relatedScore);
    }

    /**
     * 只含空格、换行和制表符的空白文本经清洗后没有任何特征，应返回长度 64 的全零向量，
     * 既不做归一化，也不抛出异常。
     */
    @Test
    void blankTextProducesZeroVector() {
        // vector 是 64 维向量化器对空白文本的输出，预期每个分量都是 0.0。
        float[] vector = new LocalHashingEmbeddingProvider(64).embed(" \n\t ");
        assertEquals(64, vector.length);
        // 逐维确认空白文本没有产生任何非零特征。
        for (float value : vector) {
            assertEquals(0.0f, value);
        }
    }

    /**
     * 向量维度必须是 16 到 65536 之间的 2 的幂：0（非正数）、8（小于下界）、500（不是 2 的幂）
     * 都会在构造时抛出 IllegalArgumentException。
     */
    @Test
    void rejectsInvalidDimensions() {
        // 0 维不合法：非正数，而且小于最小维度 16。
        assertThrows(IllegalArgumentException.class, () -> new LocalHashingEmbeddingProvider(0));
        // 8 维不合法：虽然是 2 的幂，但小于最小维度 16。
        assertThrows(IllegalArgumentException.class, () -> new LocalHashingEmbeddingProvider(8));
        // 500 维不合法：虽然在范围内，但不是 2 的幂。
        assertThrows(IllegalArgumentException.class, () -> new LocalHashingEmbeddingProvider(500));
    }

    /**
     * 计算两个等长向量的余弦相似度，供相似度比较测试使用。
     *
     * @param left  第一个向量
     * @param right 第二个向量，长度必须与 left 相同
     * @return 两向量的余弦相似度；若任一向量为零向量，分母为 0，会得到 NaN
     */
    private double cosine(float[] left, float[] right) {
        // dot 为两向量的点积，leftNorm 与 rightNorm 为各自分量的平方和（未开方）。
        double dot = 0.0;
        double leftNorm = 0.0;
        double rightNorm = 0.0;
        // 逐维累加点积和各自的平方和。
        for (int i = 0; i < left.length; i++) {
            dot += (double) left[i] * right[i];
            leftNorm += (double) left[i] * left[i];
            rightNorm += (double) right[i] * right[i];
        }
        return dot / (Math.sqrt(leftNorm) * Math.sqrt(rightNorm));
    }
}
