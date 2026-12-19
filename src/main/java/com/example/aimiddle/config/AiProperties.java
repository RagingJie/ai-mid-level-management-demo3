package com.example.aimiddle.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * AI 相关配置属性，绑定配置前缀 {@code app.ai}。
 *
 * <p>包含默认 AI 底座选择、生成参数、HTTP 超时、DeepSeek/Qwen 两套底座连接信息，
 * 以及文本向量化配置。未在外部配置覆盖时，字段使用下方声明的默认值。</p>
 */
@Component
@ConfigurationProperties(prefix = "app.ai")
public class AiProperties {

    /**
     * 默认 AI 底座类型，支持 auto、mock、deepseek、qwen，字段默认值为 mock。
     * 选择 auto 时，配置了 DeepSeek API Key 就使用 deepseek，否则回退到 mock。
     */
    private String provider = "mock";
    /** 对话生成使用的默认采样温度；请求未显式指定时采用，默认 0.7。 */
    private double defaultTemperature = 0.7;
    /** 对话生成默认允许的最大输出 token 数；请求未显式指定时采用，默认 1024。 */
    private int defaultMaxTokens = 1024;
    /** 调用 AI 或向量服务时建立 HTTP 连接的超时时间（毫秒），默认 5000。 */
    private long connectTimeoutMs = 5000;
    /** 调用 AI 或向量服务时等待响应的读取超时时间（毫秒），默认 60000。 */
    private long readTimeoutMs = 60000;
    /** DeepSeek 底座的连接与模型配置，默认是各字段均未赋值的空 Provider。 */
    private Provider deepseek = new Provider();
    /** Qwen 对话底座的连接与模型配置，默认是各字段均未赋值的空 Provider。 */
    private Provider qwen = new Provider();
    /** 文本向量化配置，默认使用 local 提供方。 */
    private Embedding embedding = new Embedding();

    /**
     * 获取默认 AI 底座类型。
     *
     * @return 底座类型标识，字段默认值为 mock
     */
    public String getProvider() {
        return provider;
    }

    /**
     * 设置默认 AI 底座类型。
     *
     * @param provider 可选 auto、mock、deepseek、qwen
     */
    public void setProvider(String provider) {
        this.provider = provider;
    }

    /**
     * 获取对话生成使用的默认采样温度。
     *
     * @return 默认采样温度，默认 0.7
     */
    public double getDefaultTemperature() {
        return defaultTemperature;
    }

    /**
     * 设置对话生成使用的默认采样温度；未配置时字段默认 0.7。
     *
     * @param defaultTemperature 采样温度
     */
    public void setDefaultTemperature(double defaultTemperature) {
        this.defaultTemperature = defaultTemperature;
    }

    /**
     * 获取对话生成默认允许的最大输出 token 数。
     *
     * @return 最大输出 token 数，默认 1024
     */
    public int getDefaultMaxTokens() {
        return defaultMaxTokens;
    }

    /**
     * 设置对话生成默认允许的最大输出 token 数；未配置时字段默认 1024。
     *
     * @param defaultMaxTokens 最大输出 token 数
     */
    public void setDefaultMaxTokens(int defaultMaxTokens) {
        this.defaultMaxTokens = defaultMaxTokens;
    }

    /**
     * 获取调用 AI 或向量服务时建立 HTTP 连接的超时时间。
     *
     * @return 连接超时时间（毫秒），默认 5000
     */
    public long getConnectTimeoutMs() {
        return connectTimeoutMs;
    }

    /**
     * 设置调用 AI 或向量服务时建立 HTTP 连接的超时时间；未配置时字段默认 5000。
     *
     * @param connectTimeoutMs 连接超时时间（毫秒）
     */
    public void setConnectTimeoutMs(long connectTimeoutMs) {
        this.connectTimeoutMs = connectTimeoutMs;
    }

    /**
     * 获取调用 AI 或向量服务时等待响应的读取超时时间。
     *
     * @return 读取超时时间（毫秒），默认 60000
     */
    public long getReadTimeoutMs() {
        return readTimeoutMs;
    }

    /**
     * 设置调用 AI 或向量服务时等待响应的读取超时时间；未配置时字段默认 60000。
     *
     * @param readTimeoutMs 读取超时时间（毫秒）
     */
    public void setReadTimeoutMs(long readTimeoutMs) {
        this.readTimeoutMs = readTimeoutMs;
    }

    /**
     * 获取 DeepSeek 底座的连接与模型配置。
     *
     * @return DeepSeek 底座配置，字段默认是无连接信息的空 Provider
     */
    public Provider getDeepseek() {
        return deepseek;
    }

    /**
     * 设置 DeepSeek 底座的连接与模型配置。
     *
     * @param deepseek DeepSeek 底座配置
     */
    public void setDeepseek(Provider deepseek) {
        this.deepseek = deepseek;
    }

    /**
     * 获取 Qwen 对话底座的连接与模型配置。
     *
     * @return Qwen 对话底座配置，字段默认是无连接信息的空 Provider
     */
    public Provider getQwen() {
        return qwen;
    }

    /**
     * 设置 Qwen 对话底座的连接与模型配置。
     *
     * @param qwen Qwen 对话底座配置
     */
    public void setQwen(Provider qwen) {
        this.qwen = qwen;
    }

    /**
     * 获取文本向量化配置。
     *
     * @return 文本向量化配置，默认使用 local 提供方
     */
    public Embedding getEmbedding() {
        return embedding;
    }

    /**
     * 设置文本向量化配置。
     *
     * @param embedding 文本向量化配置
     */
    public void setEmbedding(Embedding embedding) {
        this.embedding = embedding;
    }

    /**
     * 单个 AI 底座的连接与模型配置。
     *
     * <p>可通过 {@code app.ai.deepseek} 或 {@code app.ai.qwen} 下的
     * {@code base-url}、{@code api-key}、{@code model} 注入；字段本身未声明默认值。</p>
     */
    public static class Provider {

        /** 底座 API 的基础 URL，字段未声明默认值。 */
        private String baseUrl;
        /** 调用底座所用的 API Key，字段未声明默认值；属于敏感凭据，不应输出到日志或响应。 */
        private String apiKey;
        /** 调用底座时指定的模型名称，字段未声明默认值。 */
        private String model;

        /**
         * 获取底座 API 的基础 URL。
         *
         * @return 基础 URL；未配置时为 null
         */
        public String getBaseUrl() {
            return baseUrl;
        }

        /**
         * 设置底座 API 的基础 URL。
         *
         * @param baseUrl 底座 API 的基础 URL
         */
        public void setBaseUrl(String baseUrl) {
            this.baseUrl = baseUrl;
        }

        /**
         * 获取调用底座的 API Key。
         *
         * @return API Key；未配置时为 null
         */
        public String getApiKey() {
            return apiKey;
        }

        /**
         * 设置调用底座的 API Key。
         *
         * @param apiKey API Key（敏感凭据，不应写入日志或响应）
         */
        public void setApiKey(String apiKey) {
            this.apiKey = apiKey;
        }

        /**
         * 获取调用底座时指定的模型名称。
         *
         * @return 模型名称；未配置时为 null
         */
        public String getModel() {
            return model;
        }

        /**
         * 设置调用底座时指定的模型名称。
         *
         * @param model 模型名称
         */
        public void setModel(String model) {
            this.model = model;
        }
    }

    /**
     * 文本向量化配置，绑定配置前缀 {@code app.ai.embedding}。
     */
    public static class Embedding {

        /** 向量化提供方类型，可选 local、qwen，默认 local。 */
        private String provider = "local";
        /** 本地哈希向量化提供方生成的向量维度，仅 provider 为 local 时生效，默认 512。 */
        private int localDimensions = 512;
        /** 使用 Qwen 向量化时指定的模型名称，仅 provider 为 qwen 时生效，默认 text-embedding-v4。 */
        private String qwenModel = "text-embedding-v4";

        /**
         * 获取向量化提供方类型。
         *
         * @return 提供方类型，默认 local
         */
        public String getProvider() {
            return provider;
        }

        /**
         * 设置向量化提供方类型。
         *
         * @param provider 可选 local、qwen
         */
        public void setProvider(String provider) {
            this.provider = provider;
        }

        /**
         * 获取本地哈希向量化提供方生成的向量维度。
         *
         * @return 向量维度，默认 512
         */
        public int getLocalDimensions() {
            return localDimensions;
        }

        /**
         * 设置本地哈希向量化提供方生成的向量维度。
         *
         * @param localDimensions 向量维度
         */
        public void setLocalDimensions(int localDimensions) {
            this.localDimensions = localDimensions;
        }

        /**
         * 获取 Qwen 向量化使用的模型名称。
         *
         * @return 模型名称，默认 text-embedding-v4
         */
        public String getQwenModel() {
            return qwenModel;
        }

        /**
         * 设置 Qwen 向量化使用的模型名称。
         *
         * @param qwenModel 模型名称
         */
        public void setQwenModel(String qwenModel) {
            this.qwenModel = qwenModel;
        }
    }
}
