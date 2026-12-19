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

@Service
public class RagRetrievalService {

    private static final Logger log = LoggerFactory.getLogger(RagRetrievalService.class);
    private final RagRepository ragRepository;
    private final EmbeddingProvider embeddingProvider;
    private final ObjectMapper objectMapper;
    private final RagProperties ragProperties;
    private final OutputSanitizer outputSanitizer;

    public RagRetrievalService(RagRepository ragRepository, EmbeddingProvider embeddingProvider,
                               ObjectMapper objectMapper, RagProperties ragProperties,
                               OutputSanitizer outputSanitizer) {
        this.ragRepository = ragRepository;
        this.embeddingProvider = embeddingProvider;
        this.objectMapper = objectMapper;
        this.ragProperties = ragProperties;
        this.outputSanitizer = outputSanitizer;
    }

    public RagSearchResponse search(RagSearchRequest request) {
        String query = request.query() == null ? "" : request.query().strip();
        if (query.isEmpty()) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "query 不能为空");
        }
        int topK = resolveTopK(request.topK());
        List<RagSearchResult> results = retrieve(query, topK).stream().map(this::toSearchResult).toList();
        log.info("[RAG_SEARCH] 检索完成 traceId={} queryLength={} topK={} returned={} bestScore={}",
                TraceContext.getOrCreate(), query.length(), topK, results.size(),
                results.isEmpty() ? "-" : results.get(0).score());
        return new RagSearchResponse(query, topK, results);
    }

    /**
     * 全量加载切片向量，按余弦相似度降序取前 topK。原型阶段使用内存暴力检索，无需外部向量库。
     */
    public List<RetrievedChunk> retrieve(String query, int topK) {
        List<ChunkRow> rows = ragRepository.findAllChunks();
        if (rows.isEmpty()) {
            return List.of();
        }
        float[] queryVector = embeddingProvider.embed(query);
        List<RetrievedChunk> scored = new ArrayList<>(rows.size());
        for (ChunkRow row : rows) {
            float[] storedVector = parseEmbedding(row);
            if (storedVector.length != queryVector.length) {
                throw new ApiException(ErrorCode.EMBEDDING_ERROR,
                        "向量维度不一致：切换向量化提供方后请清空并重新上传文档");
            }
            scored.add(new RetrievedChunk(row.documentId(), row.filename(), row.chunkIndex(),
                    cosine(queryVector, storedVector), row.content()));
        }
        scored.sort((left, right) -> {
            int byScore = Double.compare(right.score(), left.score());
            if (byScore != 0) {
                return byScore;
            }
            int byDocument = left.documentId().compareTo(right.documentId());
            if (byDocument != 0) {
                return byDocument;
            }
            return Integer.compare(left.chunkIndex(), right.chunkIndex());
        });
        return new ArrayList<>(scored.subList(0, Math.min(topK, scored.size())));
    }

    public int resolveTopK(Integer requested) {
        int topK = requested == null ? ragProperties.getDefaultTopK() : requested;
        if (topK < 1 || topK > ragProperties.getMaxTopK()) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR,
                    "topK 必须在 1 到 " + ragProperties.getMaxTopK() + " 之间");
        }
        return topK;
    }

    public RagSearchResult toSearchResult(RetrievedChunk chunk) {
        return new RagSearchResult(
                chunk.documentId(),
                chunk.filename(),
                chunk.chunkIndex(),
                roundScore(chunk.score()),
                outputSanitizer.sanitize(chunk.content()));
    }

    private float[] parseEmbedding(ChunkRow row) {
        try {
            float[] vector = objectMapper.readValue(row.embeddingJson(), float[].class);
            if (vector == null) {
                throw new ApiException(ErrorCode.EMBEDDING_ERROR, "已存储的向量数据无法解析，请重新上传文档");
            }
            return vector;
        } catch (ApiException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ApiException(ErrorCode.EMBEDDING_ERROR, "已存储的向量数据无法解析，请重新上传文档");
        }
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
        if (leftNorm == 0.0 || rightNorm == 0.0) {
            return 0.0;
        }
        return dot / (Math.sqrt(leftNorm) * Math.sqrt(rightNorm));
    }

    private double roundScore(double score) {
        double rounded = Math.round(score * 10000.0) / 10000.0;
        return rounded == 0.0 ? 0.0 : rounded;
    }
}
