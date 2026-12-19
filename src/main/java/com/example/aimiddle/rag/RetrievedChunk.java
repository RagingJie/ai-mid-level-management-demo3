package com.example.aimiddle.rag;

public record RetrievedChunk(
        String documentId,
        String filename,
        int chunkIndex,
        double score,
        String content) {
}
