package com.example.aimiddle.rag;

public record RagSearchResult(
        String documentId,
        String filename,
        int chunkIndex,
        double score,
        String content) {
}
