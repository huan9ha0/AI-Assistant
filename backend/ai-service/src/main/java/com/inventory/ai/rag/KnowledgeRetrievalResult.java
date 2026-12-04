package com.inventory.ai.rag;

import java.util.List;

/**
 * 知识检索内部结果，供 Service 和 Agent Tool 共享。
 */
public record KnowledgeRetrievalResult(
        String originalQuestion,
        String retrievalQuery,
        boolean queryExpanded,
        boolean hasEvidence,
        String message,
        String clarification,
        List<Evidence> evidence
) {

    /** 单条知识证据。 */
    public record Evidence(
            String source,
            String section,
            Integer chunkIndex,
            Double score,
            String content
    ) {
    }
}
