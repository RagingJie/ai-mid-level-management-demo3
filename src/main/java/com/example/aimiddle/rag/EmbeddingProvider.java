package com.example.aimiddle.rag;

/**
 * 文本向量化的可插拔抽象：上传切片和检索查询都依赖它，从而可以在本地哈希实现与 Qwen 服务之间切换。
 * 同一个应用实例中由 {@link EmbeddingConfiguration} 按配置选择一个实现，
 * 入库与查询必须使用同一实现且得到相同长度的向量；不同长度的向量不兼容，检索时会报错。
 */
public interface EmbeddingProvider {

    /**
     * 把一段文本转换为固定长度的浮点向量，用于计算向量间的余弦相似度。
     * 实现应具有确定性：同一文本再次调用应得到同一向量；空文本的处理方式由具体实现约定。
     *
     * @param text 待向量化的文本，可以是待入库的切片，也可以是用户的检索词或问题
     * @return 文本对应的向量；入库时会被序列化成 JSON 保存
     * @throws RuntimeException 具体实现可在参数不合规或远程向量服务失败时抛出运行时异常
     */
    float[] embed(String text);

    /**
     * 返回向量化实现的可读名称，用于展示或排查当前使用的提供方。
     *
     * @return 提供方名称，例如本地实现返回 {@code local-hashing}，Qwen 适配器返回 {@code qwen-embedding}
     */
    String name();
}
