package com.example.aimiddle.rag;

import com.example.aimiddle.common.ApiException;
import com.example.aimiddle.common.ErrorCode;
import com.example.aimiddle.common.TraceContext;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
public class RagDocumentService {

    private static final Logger log = LoggerFactory.getLogger(RagDocumentService.class);
    private static final long MAX_FILE_BYTES = 2L * 1024 * 1024;

    private final RagRepository ragRepository;
    private final TextChunker textChunker;
    private final EmbeddingProvider embeddingProvider;
    private final ObjectMapper objectMapper;

    public RagDocumentService(RagRepository ragRepository, TextChunker textChunker,
                              EmbeddingProvider embeddingProvider, ObjectMapper objectMapper) {
        this.ragRepository = ragRepository;
        this.textChunker = textChunker;
        this.embeddingProvider = embeddingProvider;
        this.objectMapper = objectMapper;
    }

    /**
     * 上传文档：校验类型与 UTF-8 编码 -> 切片 -> 向量化 -> 入库（文档 + 切片 + 向量）。
     */
    @Transactional
    public DocumentInfo upload(MultipartFile file) {
        if (file == null) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "缺少上传文件");
        }
        String filename = sanitizeFilename(file.getOriginalFilename());
        String lowerName = filename.toLowerCase(Locale.ROOT);
        if (!lowerName.endsWith(".txt") && !lowerName.endsWith(".md")) {
            throw new ApiException(ErrorCode.UNSUPPORTED_FILE_TYPE);
        }
        if (file.isEmpty()) {
            throw new ApiException(ErrorCode.EMPTY_DOCUMENT);
        }
        if (file.getSize() > MAX_FILE_BYTES) {
            throw new ApiException(ErrorCode.FILE_TOO_LARGE);
        }

        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException ex) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "读取上传文件失败");
        }
        if (bytes.length > MAX_FILE_BYTES) {
            throw new ApiException(ErrorCode.FILE_TOO_LARGE);
        }

        String text = decodeUtf8(bytes);
        if (!text.isEmpty() && text.charAt(0) == '\uFEFF') {
            text = text.substring(1);
        }
        List<String> chunks = textChunker.split(text);
        if (chunks.isEmpty()) {
            throw new ApiException(ErrorCode.EMPTY_DOCUMENT);
        }

        List<String> embeddingJsonList = new ArrayList<>(chunks.size());
        for (String chunk : chunks) {
            float[] vector = embeddingProvider.embed(chunk);
            try {
                embeddingJsonList.add(objectMapper.writeValueAsString(vector));
            } catch (JsonProcessingException ex) {
                throw new IllegalStateException("向量序列化失败", ex);
            }
        }

        DocumentInfo document = new DocumentInfo(
                UUID.randomUUID().toString(), filename, bytes.length, chunks.size(), LocalDateTime.now());
        ragRepository.insertDocument(document);
        ragRepository.insertChunks(document.documentId(), chunks, embeddingJsonList);
        log.info("[RAG_DOC] 上传成功 traceId={} documentId={} filename={} sizeBytes={} chunks={}",
                TraceContext.getOrCreate(), document.documentId(), document.filename(), bytes.length, chunks.size());
        return document;
    }

    @Transactional(readOnly = true)
    public DocumentListResponse list() {
        List<DocumentInfo> documents = ragRepository.listDocuments();
        log.debug("[RAG_DOC] 查询文档列表 traceId={} total={}", TraceContext.getOrCreate(), documents.size());
        return new DocumentListResponse(documents.size(), documents);
    }

    @Transactional
    public DocumentDeleteResponse delete(String documentId) {
        if (documentId == null || documentId.isBlank() || !ragRepository.deleteDocument(documentId)) {
            throw new ApiException(ErrorCode.DOCUMENT_NOT_FOUND);
        }
        log.info("[RAG_DOC] 删除成功 traceId={} documentId={}", TraceContext.getOrCreate(), documentId);
        return new DocumentDeleteResponse(documentId, true);
    }

    private String sanitizeFilename(String originalFilename) {
        if (originalFilename == null || originalFilename.isBlank()) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "缺少文件名");
        }
        String name = originalFilename.replace('\\', '/');
        int slash = name.lastIndexOf('/');
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        name = name.replaceAll("\\p{Cntrl}", "").strip();
        if (name.isEmpty()) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "文件名不能为空");
        }
        if (name.length() > 255) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "文件名长度不能超过 255 字符");
        }
        return name;
    }

    private String decodeUtf8(byte[] bytes) {
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
        } catch (CharacterCodingException ex) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "文件必须是 UTF-8 编码的纯文本");
        }
    }
}
