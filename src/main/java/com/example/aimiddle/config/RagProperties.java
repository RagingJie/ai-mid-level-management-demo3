package com.example.aimiddle.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * RAG（检索增强生成）配置属性，绑定配置前缀 {@code app.rag}。
 *
 * <p>集中管理文档切片长度与重叠、检索条数限制以及问答阶段的模型采样温度；
 * 未在外部配置覆盖时使用各字段声明的默认值。</p>
 */
@Component
@ConfigurationProperties(prefix = "app.rag")
public class RagProperties {

    /** 单个文本切片的最大长度（按 Java 字符串长度计），默认 500；必须大于 0。 */
    private int chunkSize = 500;
    /** 相邻切片保留的重叠长度（按 Java 字符串长度计），默认 80；必须大于等于 0 且小于 chunkSize。 */
    private int chunkOverlap = 80;
    /** 请求未指定 topK 时默认返回的检索片段数，默认 4。 */
    private int defaultTopK = 4;
    /** 允许请求的 topK 最大值，topK 必须在 1 到该值之间，默认 10。 */
    private int maxTopK = 10;
    /** RAG 问答调用模型时使用的采样温度，默认 0.2。 */
    private double askTemperature = 0.2;

    /**
     * 获取单个文本切片的最大长度。
     *
     * @return 切片最大长度（按 Java 字符串长度计），默认 500
     */
    public int getChunkSize() {
        return chunkSize;
    }

    /**
     * 设置单个文本切片的最大长度；该值必须大于 0。
     *
     * @param chunkSize 切片最大长度（按 Java 字符串长度计）
     */
    public void setChunkSize(int chunkSize) {
        this.chunkSize = chunkSize;
    }

    /**
     * 获取相邻切片保留的重叠长度。
     *
     * @return 重叠长度（按 Java 字符串长度计），默认 80
     */
    public int getChunkOverlap() {
        return chunkOverlap;
    }

    /**
     * 设置相邻切片的重叠长度；必须大于等于 0 且小于 chunkSize。
     *
     * @param chunkOverlap 重叠长度（按 Java 字符串长度计）
     */
    public void setChunkOverlap(int chunkOverlap) {
        this.chunkOverlap = chunkOverlap;
    }

    /**
     * 获取请求未指定 topK 时采用的默认检索条数。
     *
     * @return 默认检索条数，默认 4
     */
    public int getDefaultTopK() {
        return defaultTopK;
    }

    /**
     * 设置请求未指定 topK 时采用的默认检索条数。
     *
     * @param defaultTopK 默认检索条数
     */
    public void setDefaultTopK(int defaultTopK) {
        this.defaultTopK = defaultTopK;
    }

    /**
     * 获取 topK 允许的最大值。
     *
     * @return topK 上限，默认 10
     */
    public int getMaxTopK() {
        return maxTopK;
    }

    /**
     * 设置 topK 允许的最大值。
     *
     * @param maxTopK topK 上限
     */
    public void setMaxTopK(int maxTopK) {
        this.maxTopK = maxTopK;
    }

    /**
     * 获取 RAG 问答调用模型时使用的采样温度。
     *
     * @return 采样温度，默认 0.2
     */
    public double getAskTemperature() {
        return askTemperature;
    }

    /**
     * 设置 RAG 问答调用模型时使用的采样温度。
     *
     * @param askTemperature 采样温度
     */
    public void setAskTemperature(double askTemperature) {
        this.askTemperature = askTemperature;
    }
}
