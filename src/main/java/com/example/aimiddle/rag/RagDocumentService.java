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

/**
 * RAG 文档服务，负责文档从上传到可检索的完整链路：
 * 校验文件类型、大小与 UTF-8 编码，切分文本，逐片调用 {@link EmbeddingProvider} 向量化，
 * 把文档元数据、切片正文和向量 JSON 入库，以及提供文档列表和删除能力。
 * 上传和删除带事务，保证同一文档的元数据与其切片一起提交或回滚；列表查询为只读事务。
 */
@Service
public class RagDocumentService {

    /** 文档服务日志记录器，记录上传成功、列表查询和删除结果。 */
    private static final Logger log = LoggerFactory.getLogger(RagDocumentService.class);
    /** 单个上传文件允许的最大字节数：2 MiB（2 × 1024 × 1024 字节）。 */
    private static final long MAX_FILE_BYTES = 2L * 1024 * 1024;

    /** 知识库数据访问层，用于写入文档及切片、查询列表和删除记录。 */
    private final RagRepository ragRepository;
    /** 文本切片器，按配置的最大长度和重叠字符数把正文切为若干片段。 */
    private final TextChunker textChunker;
    /** 向量化提供方，对每个切片生成向量；实际保存为 JSON 浮点数组以便之后检索。 */
    private final EmbeddingProvider embeddingProvider;
    /** Jackson 对象映射器，用于把每个切片的向量序列化为 JSON 字符串后入库。 */
    private final ObjectMapper objectMapper;

    /**
     * 通过构造器注入文档入库所需的仓储、切片器、向量化提供方和 JSON 映射器。
     *
     * @param ragRepository 文档与切片数据访问层
     * @param textChunker 文本切片组件
     * @param embeddingProvider 将切片转换为向量的提供方
     * @param objectMapper 用于序列化向量 JSON 的 Jackson 映射器
     */
    public RagDocumentService(RagRepository ragRepository, TextChunker textChunker,
                              EmbeddingProvider embeddingProvider, ObjectMapper objectMapper) {
        this.ragRepository = ragRepository;
        this.textChunker = textChunker;
        this.embeddingProvider = embeddingProvider;
        this.objectMapper = objectMapper;
    }

    /**
     * 上传文档：校验类型与 UTF-8 编码 -> 切片 -> 向量化 -> 入库（文档 + 切片 + 向量）。
     * 只接受 .txt 和 .md 文件（扩展名比较忽略大小写）；空文件、超过 2 MiB 的文件、非严格合法的 UTF-8 文本，
     * 以及切片后没有有效内容的文档都会被拒绝。文件声明大小和实际读取到的字节数都会检查上限；
     * 正文开头的 BOM 会在切片前去掉，但元数据中的 sizeBytes 仍按原始字节数组长度统计。
     * 每个切片生成的向量按相同顺序序列化成 JSON，并与切片正文列表一一对齐后批量写入；
     * 任一步骤抛出运行时异常，事务中的文档与切片写入会一起回滚。
     *
     * @param file 上传的 multipart 文件，不能为 null
     * @return 入库成功的文档元数据，含随机 UUID 标识、文件名、字节数、切片数和创建时间
     * @throws ApiException 缺少文件或文件名/编码不合法（VALIDATION_ERROR）、类型不是 .txt/.md
     *         （UNSUPPORTED_FILE_TYPE）、内容为空（EMPTY_DOCUMENT）、文件超限（FILE_TOO_LARGE）
     * @throws IllegalStateException 向量已生成但无法序列化为 JSON 字符串
     */
    @Transactional
    public DocumentInfo upload(MultipartFile file) {
        if (file == null) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "缺少上传文件");
        }
        String filename = sanitizeFilename(file.getOriginalFilename()); // 清理路径和控制字符后的文件名，后续用于展示和入库
        String lowerName = filename.toLowerCase(Locale.ROOT); // 仅用于扩展名比较的小写副本，Locale.ROOT 避免受系统语言影响
        if (!lowerName.endsWith(".txt") && !lowerName.endsWith(".md")) {
            throw new ApiException(ErrorCode.UNSUPPORTED_FILE_TYPE);
        }
        if (file.isEmpty()) {
            throw new ApiException(ErrorCode.EMPTY_DOCUMENT);
        }
        if (file.getSize() > MAX_FILE_BYTES) {
            throw new ApiException(ErrorCode.FILE_TOO_LARGE);
        }

        byte[] bytes; // 上传文件的原始字节；后面也用它统计大小并进行严格 UTF-8 解码
        try {
            bytes = file.getBytes();
        } catch (IOException ex) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "读取上传文件失败");
        }
        if (bytes.length > MAX_FILE_BYTES) {
            throw new ApiException(ErrorCode.FILE_TOO_LARGE);
        }

        String text = decodeUtf8(bytes); // 严格按 UTF-8 解码得到的原始文本；编码非法会在 decodeUtf8 中报错
        if (!text.isEmpty() && text.charAt(0) == '\uFEFF') {
            text = text.substring(1); // 去掉文件开头的 UTF-8 BOM，避免它作为无意义字符进入首个切片
        }
        List<String> chunks = textChunker.split(text); // 按配置切出的非空正文片段，顺序与原文一致
        if (chunks.isEmpty()) {
            throw new ApiException(ErrorCode.EMPTY_DOCUMENT);
        }

        List<String> embeddingJsonList = new ArrayList<>(chunks.size()); // 与 chunks 同下标的向量 JSON 列表，入库时两者须一一对应
        for (String chunk : chunks) { // 逐个切片调用当前向量化提供方
            float[] vector = embeddingProvider.embed(chunk); // 当前切片的向量，序列化前只存在于内存
            try {
                embeddingJsonList.add(objectMapper.writeValueAsString(vector)); // 把浮点数组转成 JSON 文本，供数据库文本列持久化
            } catch (JsonProcessingException ex) {
                throw new IllegalStateException("向量序列化失败", ex);
            }
        }

        DocumentInfo document = new DocumentInfo( // 组装待入库的文档元数据，标识随机生成，创建时间取当前本地时间
                UUID.randomUUID().toString(), filename, bytes.length, chunks.size(), LocalDateTime.now());
        ragRepository.insertDocument(document); // 先写入 documents 表的文档记录
        ragRepository.insertChunks(document.documentId(), chunks, embeddingJsonList); // 再以同一事务批量写入切片正文和向量 JSON
        log.info("[RAG_DOC] 上传成功 traceId={} documentId={} filename={} sizeBytes={} chunks={}",
                TraceContext.getOrCreate(), document.documentId(), document.filename(), bytes.length, chunks.size());
        return document;
    }

    /**
     * 查询当前知识库的全部文档元数据，列表由仓储层按创建时间倒序返回；原型阶段不做分页。
     *
     * @return 包含文档总数和按创建时间倒序排列的元数据列表的响应
     */
    @Transactional(readOnly = true)
    public DocumentListResponse list() {
        List<DocumentInfo> documents = ragRepository.listDocuments(); // 当前知识库中的全部文档元数据，不包含正文和向量
        log.debug("[RAG_DOC] 查询文档列表 traceId={} total={}", TraceContext.getOrCreate(), documents.size());
        return new DocumentListResponse(documents.size(), documents);
    }

    /**
     * 删除指定文档及其全部切片，两条删除语句在同一事务内执行。
     * 文档标识为 null、空白，或仓储层未删除到任何文档记录时，都按文档不存在处理。
     *
     * @param documentId 要删除的文档唯一标识
     * @return 删除成功时返回该标识与 {@code deleted=true}
     * @throws ApiException 标识无效或文档未找到时抛出 DOCUMENT_NOT_FOUND
     */
    @Transactional
    public DocumentDeleteResponse delete(String documentId) {
        if (documentId == null || documentId.isBlank() || !ragRepository.deleteDocument(documentId)) {
            throw new ApiException(ErrorCode.DOCUMENT_NOT_FOUND);
        }
        log.info("[RAG_DOC] 删除成功 traceId={} documentId={}", TraceContext.getOrCreate(), documentId);
        return new DocumentDeleteResponse(documentId, true);
    }

    /**
     * 清理上传时携带的原始文件名，只保留纯文件名称供展示与保存。
     * 把反斜杠统一成正斜杠后截取最后一个路径分隔符之后的部分，去掉控制字符和首尾空白，
     * 再校验结果非空且不超过 255 个字符（与 documents 表的文件名字段长度一致）。
     *
     * @param originalFilename 浏览器或客户端提供的原始文件名，允许为 null
     * @return 去除路径、控制字符和首尾空白后的文件名；不会用于访问服务器本地文件系统
     * @throws ApiException 原始文件名为 null 或空白、清理后为空、或文件名长度超过 255 个字符时抛出 VALIDATION_ERROR
     */
    private String sanitizeFilename(String originalFilename) {
        if (originalFilename == null || originalFilename.isBlank()) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "缺少文件名");
        }
        String name = originalFilename.replace('\\', '/'); // 统一路径分隔符，使 Windows 风格和 POSIX 风格路径都按 / 截取
        int slash = name.lastIndexOf('/'); // 最后一个路径分隔符的位置；-1 表示没有目录部分
        if (slash >= 0) {
            name = name.substring(slash + 1); // 只保留路径最后一段，不保留客户端可能传来的目录信息
        }
        name = name.replaceAll("\\p{Cntrl}", "").strip(); // 删除控制字符并去掉首尾空白，防止不可见字符混入文件名
        if (name.isEmpty()) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "文件名不能为空");
        }
        if (name.length() > 255) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "文件名长度不能超过 255 字符");
        }
        return name;
    }

    /**
     * 严格按 UTF-8 解码上传字节，不使用替换字符掩盖非法编码。
     * 遇到格式错误字节序列或无法映射的字符时立即报告异常，并转换为参数校验错误。
     * 这里保留解码后的全部字符（包括可能存在的 BOM），由调用方决定是否去除 BOM。
     *
     * @param bytes 已读取的上传文件原始字节
     * @return 解码后的 Java 字符串
     * @throws ApiException 字节序列不是合法的 UTF-8 时抛出 VALIDATION_ERROR，提示必须是 UTF-8 编码的纯文本
     */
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
