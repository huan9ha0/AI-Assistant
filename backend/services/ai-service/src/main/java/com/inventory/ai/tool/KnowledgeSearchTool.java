package com.inventory.ai.tool;

import com.inventory.ai.dto.KnowledgeSearchRequestDTO;
import com.inventory.ai.rag.KnowledgeRetrievalResult;
import com.inventory.ai.service.KnowledgeService;
import com.inventory.common.exception.BusinessException;
import com.inventory.common.exception.ErrorCode;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import java.util.List;

/** 主 Agent 使用的知识库检索工具。 */
@Component
public class KnowledgeSearchTool {

    private static final int DEFAULT_TOP_K = 4;
    private static final int MAX_QUESTION_LENGTH = 500;

    private final KnowledgeService knowledgeService;

    public KnowledgeSearchTool(@Lazy KnowledgeService knowledgeService) {
        this.knowledgeService = knowledgeService;
    }

    /**
     * 检索项目文档和业务知识，只返回证据，由主 Agent 负责组织最终回答。
     */
    @Tool(
            name = "search_knowledge",
            description = "检索系统制度、业务流程、字段含义、角色权限和进销存知识。"
                    + "仅当项目文档依据是回答所必需时使用；当前库存和订单事实应使用业务查询工具。"
    )
    public KnowledgeRetrievalResult search(
            @ToolParam(description = "主查询，必要时按已有对话补齐指代；保留用户所问对象和条件，不新增诉求")
            String question,
            @ToolParam(required = false, description = "简单明确的问题省略或传空数组；确需不同检索视角时最多2条，每条不超过200字，不新增未问的流程或条件")
            List<String> additionalQueries
    ) {
        if (question == null || question.isBlank()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR.getCode(), "知识检索问题不能为空");
        }
        String normalized = question.trim();
        if (normalized.length() > MAX_QUESTION_LENGTH) {
            throw new BusinessException(ErrorCode.PARAM_ERROR.getCode(), "知识检索问题不能超过500个字符");
        }

        KnowledgeSearchRequestDTO request = new KnowledgeSearchRequestDTO();
        request.setQuestion(normalized);
        request.setAdditionalQueries(additionalQueries);
        request.setTopK(DEFAULT_TOP_K);
        return knowledgeService.retrieveForAgent(request);
    }

    /** Java 侧便捷调用，默认只使用主问题检索。 */
    public KnowledgeRetrievalResult search(String question) {
        return search(question, null);
    }
}
