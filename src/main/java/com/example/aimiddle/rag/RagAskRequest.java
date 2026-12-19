package com.example.aimiddle.rag;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RagAskRequest(
        @NotBlank(message = "不能为空")
        @Size(max = 2000, message = "长度不能超过 2000 字符")
        String question,

        @Min(value = 1, message = "必须在 1 到 50 之间")
        @Max(value = 50, message = "必须在 1 到 50 之间")
        Integer topK) {
}
