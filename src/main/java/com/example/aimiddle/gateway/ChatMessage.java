package com.example.aimiddle.gateway;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 单条对话消息，是 {@link AgentRequest} 中的消息元素。
 * <p>
 * 通过 Jakarta Validation 约束角色取值与正文长度，适配器会把它映射为
 * OpenAI 兼容协议中的 {role, content} 对象。
 *
 * @param role 消息角色，只能是 system（系统指令）、user（用户输入）或 assistant（模型回复）
 * @param content 消息正文，不能为空白且长度不能超过 8000 个字符
 */
public record ChatMessage(
        /** 消息角色：system、user 或 assistant，由下方校验注解限制取值。 */
        @NotBlank(message = "不能为空")
        @Pattern(regexp = "system|user|assistant", message = "只能是 system、user 或 assistant")
        String role,

        /** 消息正文：不能为空白，长度不能超过 8000 个字符。 */
        @NotBlank(message = "不能为空")
        @Size(max = 8000, message = "长度不能超过 8000 字符")
        String content) {
}
