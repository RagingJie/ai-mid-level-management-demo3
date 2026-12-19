package com.example.aimiddle.rag;

import java.util.List;

public record DocumentListResponse(int total, List<DocumentInfo> items) {
}
