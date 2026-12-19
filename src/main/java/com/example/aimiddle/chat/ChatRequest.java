package com.example.aimiddle.chat;

import com.example.aimiddle.gateway.ChatMessage;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

public record ChatRequest(
        @NotEmpty(message = "不能为空")
        @Size(max = 20, message = "最多 20 条")
        List<@Valid ChatMessage> messages,

        @DecimalMin(value = "0.0", message = "必须在 0 到 2 之间")
        @DecimalMax(value = "2.0", message = "必须在 0 到 2 之间")
        Double temperature,

        @Min(value = 1, message = "必须在 1 到 8192 之间")
        @Max(value = 8192, message = "必须在 1 到 8192 之间")
        Integer maxTokens) {
}
