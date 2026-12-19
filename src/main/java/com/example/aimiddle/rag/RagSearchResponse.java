package com.example.aimiddle.rag;

import java.util.List;

public record RagSearchResponse(String query, int topK, List<RagSearchResult> results) {
}
