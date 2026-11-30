package com.inventory.ai.service;

import com.inventory.ai.dto.KnowledgeSearchRequestDTO;
import com.inventory.ai.rag.KnowledgeRetrievalResult;

/**
 * AI 知识库服务。
 */
public interface KnowledgeService {

    /**
     * 扫描固定知识目录并全量重建索引。
     */
    int rebuildKnowledgeBase();

    /**
     * 执行知识检索，供主 Agent 的 RAG Tool 使用。
     */
    KnowledgeRetrievalResult retrieveForAgent(KnowledgeSearchRequestDTO request);
}
