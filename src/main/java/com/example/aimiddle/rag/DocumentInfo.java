package com.example.aimiddle.rag;

import java.time.LocalDateTime;

public record DocumentInfo(
        String documentId,
        String filename,
        long sizeBytes,
        int chunkCount,
        LocalDateTime createdAt) {
}
