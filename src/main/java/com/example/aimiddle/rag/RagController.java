package com.example.aimiddle.rag;

import com.example.aimiddle.common.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * RAG 知识库的 REST 控制层，统一挂载在 {@code /api/v1/rag} 路径下。
 * 提供文档上传、文档列表、文档删除、相似度检索和基于资料的问答五类接口；
 * 控制器只负责接收 HTTP 参数并统一包装为 {@code ApiResponse}，业务由各服务类处理。
 */
@RestController
@RequestMapping("/api/v1/rag")
public class RagController {

    /** 文档服务，负责上传校验、切片、向量化和文档元数据管理。 */
    private final RagDocumentService ragDocumentService;
    /** 检索服务，负责对查询向量化并按余弦相似度返回 topK 片段。 */
    private final RagRetrievalService ragRetrievalService;
    /** 问答服务，负责检索资料、拼装受约束的提示词并调用模型生成回答。 */
    private final RagAskService ragAskService;

    /**
     * 通过构造器注入三个业务服务，由 Spring 自动完成装配。
     *
     * @param ragDocumentService 文档上传、列表和删除服务
     * @param ragRetrievalService 向量检索服务
     * @param ragAskService RAG 问答服务
     */
    public RagController(RagDocumentService ragDocumentService, RagRetrievalService ragRetrievalService,
                         RagAskService ragAskService) {
        this.ragDocumentService = ragDocumentService;
        this.ragRetrievalService = ragRetrievalService;
        this.ragAskService = ragAskService;
    }

    /**
     * 上传一份纯文本文档（{@code multipart/form-data}，表单字段名为 {@code file}）。
     * 文档经类型、大小和编码校验后会被切片、向量化并入库。
     *
     * @param file 上传的 .txt 或 .md 文件，不能为空
     * @return 成功时以 {@code ApiResponse} 包装新文档的元数据（标识、文件名、大小、切片数和创建时间）
     */
    @PostMapping(value = "/documents", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<DocumentInfo> upload(@RequestParam("file") MultipartFile file) {
        return ApiResponse.ok(ragDocumentService.upload(file));
    }

    /**
     * 查询知识库中全部文档的元数据，按创建时间倒序返回。
     *
     * @return 以 {@code ApiResponse} 包装的文档总数与文档元数据列表
     */
    @GetMapping("/documents")
    public ApiResponse<DocumentListResponse> list() {
        return ApiResponse.ok(ragDocumentService.list());
    }

    /**
     * 按文档标识删除文档，同时删除该文档的全部切片及向量。
     *
     * @param documentId 路径中的文档唯一标识
     * @return 删除成功时返回被删除的文档标识和 {@code deleted=true}
     */
    @DeleteMapping("/documents/{documentId}")
    public ApiResponse<DocumentDeleteResponse> delete(@PathVariable String documentId) {
        return ApiResponse.ok(ragDocumentService.delete(documentId));
    }

    /**
     * 在知识库中做相似度检索，只返回命中片段，不调用生成模型。
     *
     * @param request 经过校验的检索请求体，包含查询文本与可选的 topK
     * @return 以 {@code ApiResponse} 包装的查询回显、实际 topK 和按相关度排序的命中结果
     */
    @PostMapping("/search")
    public ApiResponse<RagSearchResponse> search(@Valid @RequestBody RagSearchRequest request) {
        return ApiResponse.ok(ragRetrievalService.search(request));
    }

    /**
     * 基于知识库资料回答问题：先检索相关片段，再让模型依据这些资料生成回答。
     *
     * @param request 经过校验的问答请求体，包含问题与可选的 topK
     * @return 以 {@code ApiResponse} 包装的回答、模型信息、Token 用量、耗时与引用片段
     */
    @PostMapping("/ask")
    public ApiResponse<RagAskResponse> ask(@Valid @RequestBody RagAskRequest request) {
        return ApiResponse.ok(ragAskService.ask(request));
    }
}
