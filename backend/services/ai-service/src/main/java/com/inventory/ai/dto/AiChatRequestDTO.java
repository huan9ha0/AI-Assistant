package com.inventory.ai.dto;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * AI对话请求参数
 */
public record AiChatRequestDTO(
        @Size(max = 1000, message = "用户消息不能超过1000个字符") String message,
        @Size(max = 64, message = "会话ID不能超过64个字符")
        @Pattern(regexp = "^[A-Za-z0-9-]*$", message = "会话ID格式不合法") String conversationId,
        @Pattern(regexp = "MESSAGE|CONFIRM_EXECUTION|REJECT_EXECUTION", message = "对话动作不支持") String action,
        @Size(max = 64, message = "执行ID不能超过64个字符")
        @Pattern(regexp = "^[A-Za-z0-9-]*$", message = "执行ID格式不合法") String executionId,
        @Positive(message = "执行版本必须为正数") Integer executionRevision
) {
}
