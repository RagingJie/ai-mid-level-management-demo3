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

@RestController
@RequestMapping("/api/v1/rag")
public class RagController {

    private final RagDocumentService ragDocumentService;
    private final RagRetrievalService ragRetrievalService;
    private final RagAskService ragAskService;

    public RagController(RagDocumentService ragDocumentService, RagRetrievalService ragRetrievalService,
                         RagAskService ragAskService) {
        this.ragDocumentService = ragDocumentService;
        this.ragRetrievalService = ragRetrievalService;
        this.ragAskService = ragAskService;
    }

    @PostMapping(value = "/documents", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<DocumentInfo> upload(@RequestParam("file") MultipartFile file) {
        return ApiResponse.ok(ragDocumentService.upload(file));
    }

    @GetMapping("/documents")
    public ApiResponse<DocumentListResponse> list() {
        return ApiResponse.ok(ragDocumentService.list());
    }

    @DeleteMapping("/documents/{documentId}")
    public ApiResponse<DocumentDeleteResponse> delete(@PathVariable String documentId) {
        return ApiResponse.ok(ragDocumentService.delete(documentId));
    }

    @PostMapping("/search")
    public ApiResponse<RagSearchResponse> search(@Valid @RequestBody RagSearchRequest request) {
        return ApiResponse.ok(ragRetrievalService.search(request));
    }

    @PostMapping("/ask")
    public ApiResponse<RagAskResponse> ask(@Valid @RequestBody RagAskRequest request) {
        return ApiResponse.ok(ragAskService.ask(request));
    }
}
