package com.inventory.ai.dto;

import jakarta.validation.constraints.*;
import lombok.Data;

import java.util.List;

@Data
public class KnowledgeSearchRequestDTO {

    @NotBlank(message = "检索问题不能为空")
    @Size(max = 500, message = "检索问题不能超过500个字符")
    private String question;

    /** 主 Agent 可选提供的补充检索问题。 */
    @Size(max = 2, message = "补充检索问题最多2条")
    private List<
            @NotBlank(message = "补充检索问题不能为空")
            @Size(max = 200, message = "补充检索问题不能超过200个字符")
            String> additionalQueries;

    @NotNull(message = "返回数量不能为空")
    @Min(value = 1, message = "返回数量不能小于1")
    @Max(value = 10, message = "返回数量不能超过10")
    private Integer topK;

    /**
     * 会话历史上下文（兼容字段）：由主 Agent 负责补齐问题，本字段不触发额外模型改写。
     */
    @Size(max = 2000, message = "会话历史不能超过2000个字符")
    private String conversationHistory;
}
