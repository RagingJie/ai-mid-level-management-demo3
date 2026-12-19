package com.example.aimiddle.rag;

import com.example.aimiddle.common.ApiException;
import com.example.aimiddle.common.ErrorCode;
import com.example.aimiddle.common.TraceContext;
import com.example.aimiddle.config.RagProperties;
import com.example.aimiddle.security.OutputSanitizer;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * RAG 向量检索服务：把查询文本向量化，与知识库中所有已入库切片的向量逐一计算余弦相似度，
 * 按分数降序取前 topK 条，并转换为对外可返回的引用片段。
 * 原型阶段直接从仓储层全量加载切片并在内存中暴力检索，不需要外部向量库；
 * topK 未指定时取 {@code app.rag.default-top-k}（默认 4），允许的最大值取
 * {@code app.rag.max-top-k}（默认 10）。查询与入库应使用同一个向量化实现；
 * 如果已存向量与查询向量的长度不一致，会抛出 EMBEDDING_ERROR（50002）并提示清空后重新上传。
 */
@Service
public class RagRetrievalService {

    /** 检索服务日志记录器，用于输出查询长度、topK、返回条数和最高分等摘要。 */
    private static final Logger log = LoggerFactory.getLogger(RagRetrievalService.class);
    /** 知识库数据访问层，用于全量读取切片（含文件名和已存向量 JSON）。 */
    private final RagRepository ragRepository;
    /** 查询向量化提供方，必须与上传文档时使用的向量化提供方一致。 */
    private final EmbeddingProvider embeddingProvider;
    /** Jackson 对象映射器，用于把数据库中的向量 JSON 反序列化为 float 数组。 */
    private final ObjectMapper objectMapper;
    /** RAG 配置，提供默认 topK 和允许的最大 topK。 */
    private final RagProperties ragProperties;
    /** 出口净化器，返回检索结果前对片段正文做脱敏和敏感词替换。 */
    private final OutputSanitizer outputSanitizer;

    /**
     * 通过构造器注入检索所需的仓储、向量化、JSON、配置和净化依赖。
     *
     * @param ragRepository 切片与文档数据访问层
     * @param embeddingProvider 用于向量化查询文本的提供方
     * @param objectMapper 用于解析已存向量的 JSON 映射器
     * @param ragProperties 提供默认及最大 topK 的配置对象
     * @param outputSanitizer 对返回片段正文做出口净化的组件
     */
    public RagRetrievalService(RagRepository ragRepository, EmbeddingProvider embeddingProvider,
                               ObjectMapper objectMapper, RagProperties ragProperties,
                               OutputSanitizer outputSanitizer) {
        this.ragRepository = ragRepository;
        this.embeddingProvider = embeddingProvider;
        this.objectMapper = objectMapper;
        this.ragProperties = ragProperties;
        this.outputSanitizer = outputSanitizer;
    }

    /**
     * 处理一次纯检索请求：清理查询文本、解析有效的 topK、执行相似度检索并组装响应；
     * 最后记录一条包含查询长度、topK、返回条数和最高分的检索日志。
     *
     * @param request 检索请求，包含查询文本和可选的 topK
     * @return 查询文本回显、实际 topK 及按相关度降序排列的结果列表
     * @throws ApiException 查询文本去除首尾空白后为空，或 topK 超出配置范围时抛出 VALIDATION_ERROR；
     *         已存向量无法解析或维度与查询向量不一致时抛出 EMBEDDING_ERROR
     */
    public RagSearchResponse search(RagSearchRequest request) {
        String query = request.query() == null ? "" : request.query().strip(); // 实际检索用文本：统一去掉首尾空白，null 按空串处理
        if (query.isEmpty()) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "query 不能为空");
        }
        int topK = resolveTopK(request.topK()); // 请求未给 topK 时取配置默认值，并校验是否在允许范围内
        List<RagSearchResult> results = retrieve(query, topK).stream().map(this::toSearchResult).toList(); // 把内部候选逐条转为已舍入分数、已净化正文的对外结果
        log.info("[RAG_SEARCH] 检索完成 traceId={} queryLength={} topK={} returned={} bestScore={}",
                TraceContext.getOrCreate(), query.length(), topK, results.size(),
                results.isEmpty() ? "-" : results.get(0).score());
        return new RagSearchResponse(query, topK, results);
    }

    /**
     * 全量加载切片向量，按余弦相似度降序取前 topK。原型阶段使用内存暴力检索，无需外部向量库。
     * 库中没有任何切片时直接返回空列表，不计算查询向量；否则用同一个向量化提供方编码查询，
     * 逐条解析已存向量并计算余弦分数。排序时先按分数降序，同分再按文档标识、片段顺序升序，
     * 以保证结果稳定；返回排序后的前 {@code min(topK, 切片总数)} 条。
     *
     * @param query 已清理的查询文本
     * @param topK 期望返回的最大条数，通常由 {@link #resolveTopK(Integer)} 校验得到
     * @return 新的已打分候选列表，分数为未舍入的余弦相似度，正文未做出口净化
     * @throws ApiException 已存向量 JSON 无法解析，或某条已存向量与查询向量长度不同时抛出 EMBEDDING_ERROR
     */
    public List<RetrievedChunk> retrieve(String query, int topK) {
        List<ChunkRow> rows = ragRepository.findAllChunks(); // 数据库中的全部切片及其已存向量，是内存检索的候选集
        if (rows.isEmpty()) {
            return List.of();
        }
        float[] queryVector = embeddingProvider.embed(query); // 把用户查询编码为向量，后续与每个切片向量比较方向
        List<RetrievedChunk> scored = new ArrayList<>(rows.size()); // 收集每个候选切片及其余弦分数，排序前与数据库行一一对应
        for (ChunkRow row : rows) {
            float[] storedVector = parseEmbedding(row); // 从该切片保存的 JSON 中恢复入库时的向量
            if (storedVector.length != queryVector.length) {
                throw new ApiException(ErrorCode.EMBEDDING_ERROR,
                        "向量维度不一致：切换向量化提供方后请清空并重新上传文档");
            }
            scored.add(new RetrievedChunk(row.documentId(), row.filename(), row.chunkIndex(),
                    cosine(queryVector, storedVector), row.content()));
        }
        scored.sort((left, right) -> {
            int byScore = Double.compare(right.score(), left.score()); // 先按相似度降序：比较 right 与 left，使高分排在前面
            if (byScore != 0) {
                return byScore;
            }
            int byDocument = left.documentId().compareTo(right.documentId()); // 分数相同时按文档标识升序，保证排序确定
            if (byDocument != 0) {
                return byDocument;
            }
            return Integer.compare(left.chunkIndex(), right.chunkIndex()); // 仍相同则按片段在文档内的顺序号升序
        });
        return new ArrayList<>(scored.subList(0, Math.min(topK, scored.size()))); // 截取前 topK 条（切片不足时取全部），并返回独立列表
    }

    /**
     * 解析并校验请求中的 topK：未传（null）时取配置的默认值，传入值必须在 1 到配置上限之间。
     *
     * @param requested 请求携带的 topK，可为 null
     * @return 实际生效的 topK；配置默认值在 application.yml 中为 4、上限为 10
     * @throws ApiException topK 小于 1 或大于配置的 maxTopK 时抛出 VALIDATION_ERROR
     */
    public int resolveTopK(Integer requested) {
        int topK = requested == null ? ragProperties.getDefaultTopK() : requested; // 未指定时采用配置默认值（application.yml 默认为 4）
        if (topK < 1 || topK > ragProperties.getMaxTopK()) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR,
                    "topK 必须在 1 到 " + ragProperties.getMaxTopK() + " 之间");
        }
        return topK;
    }

    /**
     * 把内部检索候选转换成对外的命中结果。
     * 分数通过 {@link #roundScore(double)} 舍入到四位小数；正文先经出口净化器脱敏并替换敏感词。
     * 不会修改传入的 {@link RetrievedChunk}。
     *
     * @param chunk 内部已打分候选切片
     * @return 可直接放入检索响应或问答引用列表的结果对象
     */
    public RagSearchResult toSearchResult(RetrievedChunk chunk) {
        return new RagSearchResult(
                chunk.documentId(),
                chunk.filename(),
                chunk.chunkIndex(),
                roundScore(chunk.score()),
                outputSanitizer.sanitize(chunk.content()));
    }

    /**
     * 把切片行中的向量 JSON 反序列化为浮点数组。
     *
     * @param row 含 {@code embeddingJson} 的切片行
     * @return 从 JSON 恢复出的向量
     * @throws ApiException JSON 解析失败或解析结果为 null 时抛出 EMBEDDING_ERROR，
     *         提示已存储的向量无法解析、需重新上传文档
     */
    private float[] parseEmbedding(ChunkRow row) {
        try {
            float[] vector = objectMapper.readValue(row.embeddingJson(), float[].class); // 按 float 数组类型读取 JSON 数值
            if (vector == null) {
                throw new ApiException(ErrorCode.EMBEDDING_ERROR, "已存储的向量数据无法解析，请重新上传文档");
            }
            return vector;
        } catch (ApiException ex) {
            throw ex; // 业务异常已经是统一错误码，保留原异常继续向上抛出
        } catch (Exception ex) {
            throw new ApiException(ErrorCode.EMBEDDING_ERROR, "已存储的向量数据无法解析，请重新上传文档");
        }
    }

    /**
     * 计算两个等长向量的余弦相似度，即点积除以两者 L2 范数之积。
     * 计算过程中用 double 累加，减少 float 中间舍入误差；
     * 任一向量为零向量（或范数为 0）时无法定义方向，约定返回 0.0。
     *
     * @param left 第一个向量，调用方保证与另一个向量等长
     * @param right 第二个向量
     * @return 余弦相似度；零向量参与时返回 0.0
     */
    private double cosine(float[] left, float[] right) {
        double dot = 0.0; // 两个向量对应分量乘积之和（点积）
        double leftNorm = 0.0; // left 向量各分量平方和，用于求 L2 范数
        double rightNorm = 0.0; // right 向量各分量平方和，用于求 L2 范数
        for (int i = 0; i < left.length; i++) {
            dot += (double) left[i] * right[i];
            leftNorm += (double) left[i] * left[i];
            rightNorm += (double) right[i] * right[i];
        }
        if (leftNorm == 0.0 || rightNorm == 0.0) {
            return 0.0;
        }
        return dot / (Math.sqrt(leftNorm) * Math.sqrt(rightNorm));
    }

    /**
     * 将相似度分数舍入到小数点后四位，并统一负零的表示。
     *
     * @param score 未舍入的余弦相似度
     * @return 保留四位小数的分数；舍入后为零时返回正的 0.0，避免展示成 -0.0
     */
    private double roundScore(double score) {
        double rounded = Math.round(score * 10000.0) / 10000.0; // 先乘 10000 取整再除回去，等价于保留四位小数
        return rounded == 0.0 ? 0.0 : rounded;
    }
}
