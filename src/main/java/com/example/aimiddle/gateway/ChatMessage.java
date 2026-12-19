package com.example.aimiddle.gateway;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record ChatMessage(
        @NotBlank(message = "不能为空")
        @Pattern(regexp = "system|user|assistant", message = "只能是 system、user 或 assistant")
        String role,

        @NotBlank(message = "不能为空")
        @Size(max = 8000, message = "长度不能超过 8000 字符")
        String content) {
}
