package com.inventory.ai.service.impl;

import com.inventory.ai.dto.KnowledgeSearchRequestDTO;
import com.inventory.ai.diagnostics.AiDiagnosticTrace;
import com.inventory.ai.rag.KnowledgeMultiQueryGenerator;
import com.inventory.ai.rag.KnowledgeMultiQueryGenerator.MultiQueryResult;
import com.inventory.ai.rag.KnowledgeMultiQueryRetriever;
import com.inventory.ai.rag.KnowledgeRetrievalResult;
import com.inventory.ai.rag.KnowledgeRetrievalResult.Evidence;
import com.inventory.ai.rag.KnowledgeReranker;
import com.inventory.ai.rag.ingestion.KnowledgeIngestionService;
import com.inventory.ai.service.KnowledgeService;
import com.inventory.common.RoleConstants;
import com.inventory.common.UserContext;
import com.inventory.common.exception.BusinessException;
import com.inventory.common.exception.ErrorCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * AI 知识库服务实现。
 *
 * <p>管理员手动全量重建固定目录中的知识索引；
 * 检索走「Agent 补充查询 → BM25+向量混合 → RRF → Rerank」。
 * 旧的内存态重建链路已移除。</p>
 */
@Slf4j
@Service
public class KnowledgeServiceImpl implements KnowledgeService {

    private final KnowledgeIngestionService ingestionService;
    private final KnowledgeMultiQueryGenerator multiQueryGenerator;
    private final KnowledgeMultiQueryRetriever multiQueryRetriever;
    private final KnowledgeReranker knowledgeReranker;

    public KnowledgeServiceImpl(KnowledgeIngestionService ingestionService,
                                KnowledgeMultiQueryGenerator multiQueryGenerator,
                                KnowledgeMultiQueryRetriever multiQueryRetriever,
                                KnowledgeReranker knowledgeReranker) {
        this.ingestionService = ingestionService;
        this.multiQueryGenerator = multiQueryGenerator;
        this.multiQueryRetriever = multiQueryRetriever;
        this.knowledgeReranker = knowledgeReranker;
    }

    /**
     * 扫描固定知识目录，完成解析和分块后清空索引并写入全部切片。
     */
    @Override
    public synchronized int rebuildKnowledgeBase() {
        ensureSystemAdmin();
        int totalChunks = ingestionService.rebuildAll();
        log.info("知识库重建完成，totalChunks={}", totalChunks);
        return totalChunks;
    }

    /**
     * 为主 Agent 检索知识证据，不在这里再次调用回答模型。
     */
    @Override
    public KnowledgeRetrievalResult retrieveForAgent(KnowledgeSearchRequestDTO request) {
        return retrieve(request);
    }

    /**
     * 执行 Agent 查询整理 + 混合检索 + Rerank 的完整召回流程。
     */
    private KnowledgeRetrievalResult retrieve(KnowledgeSearchRequestDTO request) {
        // 先由本地生成器校验参数，避免直接调用 Service 时绕过 Tool 参数保护。
        MultiQueryResult expanded = multiQueryGenerator.generate(
                request == null ? null : request.getQuestion(),
                request == null ? null : request.getAdditionalQueries()
        );
        String originalQuestion = expanded.queries().get(0);
        int finalTopK = request.getTopK();
        long start = System.currentTimeMillis();
        Map<String, Object> spanFields = new LinkedHashMap<>();
        spanFields.put("originalQuestion", originalQuestion);
        spanFields.put("finalTopK", finalTopK);
        AiDiagnosticTrace.Span retrievalSpan = AiDiagnosticTrace.span("knowledge.retrieve", spanFields);
        try {
            // 1. 记录本地整理后的主问题与可选补充问题
            Map<String, Object> expandedFields = new LinkedHashMap<>();
            expandedFields.put("originalQuestion", originalQuestion);
            expandedFields.put("expandedQueries", expanded.queries());
            expandedFields.put("source", "agent");
            expandedFields.put("clarification", expanded.clarification() == null ? "" : expanded.clarification());
            AiDiagnosticTrace.event("knowledge.retrieve.expanded", expandedFields);
            // 2. 每个问句执行混合检索（BM25 + 向量 → RRF），跨路再次 RRF 融合
            long hybridStart = System.currentTimeMillis();
            List<Document> documents = multiQueryRetriever.retrieve(expanded.queries());
            recordDocuments("knowledge.retrieve.hybridCandidates", documents);
            recordPhase("hybrid", System.currentTimeMillis() - hybridStart, documents.size());
            // 3. Rerank 截取最终证据；查询基准与检索保持一致：
            //    queries[0] 固定为主 Agent 补齐后的主问题
            String primaryQuery = expanded.queries().isEmpty()
                    ? originalQuestion : expanded.queries().get(0);
            long rerankStart = System.currentTimeMillis();
            documents = knowledgeReranker.rerank(primaryQuery, documents, finalTopK);
            recordDocuments("knowledge.retrieve.finalEvidence", documents);
            recordPhase("rerank", System.currentTimeMillis() - rerankStart, documents.size());
            Map<String, Object> completed = new LinkedHashMap<>();
            completed.put("originalQuestion", originalQuestion);
            completed.put("elapsedMillis", System.currentTimeMillis() - start);
            completed.put("evidenceCount", documents.size());
            AiDiagnosticTrace.event("knowledge.retrieve.completed", completed);
            KnowledgeRetrievalResult result = buildRetrievalResult(originalQuestion, expanded, documents);
            retrievalSpan.success(completed);
            return result;
        } catch (RuntimeException exception) {
            Map<String, Object> fields = new LinkedHashMap<>();
            fields.put("originalQuestion", originalQuestion);
            fields.put("elapsedMillis", System.currentTimeMillis() - start);
            fields.put("exception", exception.getClass().getSimpleName());
            fields.put("message", exception.getMessage() == null ? "" : exception.getMessage());
            AiDiagnosticTrace.event("knowledge.retrieve.failure", fields);
            retrievalSpan.failure(exception);
            throw exception;
        } finally {
            retrievalSpan.close();
        }
    }

    /**
     * 组装检索响应：保留原问题、实际检索问句、澄清与证据。
     */
    private KnowledgeRetrievalResult buildRetrievalResult(
            String originalQuestion, MultiQueryResult expanded, List<Document> documents
    ) {
        List<Evidence> results = documents.stream().map(this::toEvidence).toList();
        return new KnowledgeRetrievalResult(
                originalQuestion,
                expanded.queries().isEmpty()
                        ? originalQuestion : expanded.queries().get(0),
                expanded.queries().size() > 1,
                !results.isEmpty(),
                results.isEmpty()
                        ? "未检索到足够相关的知识依据，请换用业务术语重新提问"
                        : "已检索到可用于回答的知识依据",
                expanded.clarification(),
                results
        );
    }

    /** 将 Spring AI 文档转换为内部证据。 */
    private Evidence toEvidence(Document document) {
        return new Evidence(
                metadataText(document, "source"),
                metadataText(document, "section"),
                metadataInteger(document, "chunkIndex"),
                document.getScore(),
                document.getText()
        );
    }

    /**
     * 安全读取文本元数据。
     */
    private String metadataText(Document document, String key) {
        Object value = document.getMetadata().get(key);
        return value == null ? null : value.toString();
    }

    /**
     * 安全读取整数元数据。
     */
    private Integer metadataInteger(Document document, String key) {
        Object value = document.getMetadata().get(key);
        return value instanceof Number number ? number.intValue() : null;
    }

    /** 诊断开启时才把候选正文转换为可回放的轻量结构，关闭时不额外遍历文档。 */
    private void recordDocuments(String type, List<Document> documents) {
        if (AiDiagnosticTrace.current() == null) {
            return;
        }
        List<Map<String, Object>> evidence = documents.stream().map(document -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", document.getId() == null ? "" : document.getId());
            item.put("source", metadataText(document, "source"));
            item.put("section", metadataText(document, "section"));
            item.put("chunkIndex", metadataInteger(document, "chunkIndex"));
            item.put("score", document.getScore());
            item.put("content", document.getText() == null ? "" : document.getText());
            return item;
        }).toList();
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("documents", evidence);
        AiDiagnosticTrace.event(type, fields);
    }

    /** 记录检索阶段耗时，定位延迟时不必从总耗时猜测是混合召回还是重排变慢。 */
    private void recordPhase(String phase, long elapsedMillis, int documentCount) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("phase", phase);
        fields.put("elapsedMillis", elapsedMillis);
        fields.put("documentCount", documentCount);
        AiDiagnosticTrace.event("knowledge.retrieve.phase", fields);
    }

    /**
     * 知识库维护和调试能力只允许系统管理员使用。
     */
    private void ensureSystemAdmin() {
        if (!Objects.equals(UserContext.getRoleId(), RoleConstants.SYSTEM_ADMIN)) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
    }
}
