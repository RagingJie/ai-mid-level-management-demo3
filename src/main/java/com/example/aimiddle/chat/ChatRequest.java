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

/**
 * 对话接口（POST /api/v1/agent/chat）的请求体 record。
 *
 * <p>字段上使用 Jakarta Bean Validation 注解声明约束，控制器方法上的 {@code @Valid} 会触发校验；
 * temperature 与 maxTokens 可选，为 null 时由底座适配器回退到服务端默认配置。
 * "最后一条消息的 role 必须是 user" 属于业务校验，由 AgentChatService 负责。
 *
 * @param messages    对话消息列表：不能为空，最多 20 条，每条消息的 role/content 约束见 {@link ChatMessage}
 * @param temperature 采样温度：可选，取值 0.0 到 2.0（含边界），省略时使用服务端默认值
 * @param maxTokens   传给底座的 max_tokens：可选，取值 1 到 8192（含边界），省略时使用服务端默认值
 */
public record ChatRequest(
        /** 对话消息列表：至少 1 条、最多 20 条；列表元素的校验注解由 @Valid 级联触发。 */
        @NotEmpty(message = "不能为空")
        @Size(max = 20, message = "最多 20 条")
        List<@Valid ChatMessage> messages,

        /** 采样温度：可选，范围 0.0~2.0；为 null 时适配器使用服务端默认温度。 */
        @DecimalMin(value = "0.0", message = "必须在 0 到 2 之间")
        @DecimalMax(value = "2.0", message = "必须在 0 到 2 之间")
        Double temperature,

        /** 最大生成 token 数：可选，范围 1~8192；为 null 时适配器使用服务端默认值。 */
        @Min(value = 1, message = "必须在 1 到 8192 之间")
        @Max(value = 8192, message = "必须在 1 到 8192 之间")
        Integer maxTokens) {
}
