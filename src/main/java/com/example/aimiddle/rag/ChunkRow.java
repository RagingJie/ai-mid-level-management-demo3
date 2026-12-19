package com.example.aimiddle.rag;

public record ChunkRow(
        String documentId,
        String filename,
        int chunkIndex,
        String content,
        String embeddingJson) {
}
