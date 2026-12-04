package com.inventory.ai.service.impl;

import com.inventory.ai.dto.KnowledgeSearchRequestDTO;
import com.inventory.ai.rag.KnowledgeMultiQueryGenerator;
import com.inventory.ai.rag.KnowledgeMultiQueryGenerator.MultiQueryResult;
import com.inventory.ai.rag.KnowledgeMultiQueryRetriever;
import com.inventory.ai.rag.KnowledgeReranker;
import com.inventory.ai.rag.ingestion.KnowledgeIngestionService;
import com.inventory.ai.rag.KnowledgeRetrievalResult;
import com.inventory.common.UserContext;
import com.inventory.common.exception.BusinessException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.document.Document;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** 知识服务测试：覆盖手动重建及完整检索编排。 */
@ExtendWith(MockitoExtension.class)
class KnowledgeServiceImplTest {
    @Mock private KnowledgeIngestionService ingestionService;
    @Mock private KnowledgeMultiQueryGenerator multiQueryGenerator;
    @Mock private KnowledgeMultiQueryRetriever multiQueryRetriever;
    @Mock private KnowledgeReranker knowledgeReranker;

    @BeforeEach
    void setUp() { UserContext.setRoleId(1L); }

    @AfterEach
    void tearDown() { UserContext.clear(); }

    @Test
    void shouldRebuildFixedKnowledgeDirectory() {
        when(ingestionService.rebuildAll()).thenReturn(5);

        assertEquals(5, createService().rebuildKnowledgeBase());
        verify(ingestionService).rebuildAll();
    }

    @Test
    void shouldReturnEvidenceFromFullRetrievalPipeline() {
        Document evidence = document("混合检索证据");
        when(multiQueryGenerator.generate(eq("采购订单如何审核？"), isNull()))
                .thenReturn(new MultiQueryResult(List.of("采购订单如何审核？", "采购订单审核流程"), "无"));
        when(multiQueryRetriever.retrieve(anyList())).thenReturn(List.of(evidence));
        when(knowledgeReranker.rerank(eq("采购订单如何审核？"), any(), eq(4)))
                .thenReturn(List.of(evidence));

        KnowledgeRetrievalResult response = createService()
                .retrieveForAgent(request("采购订单如何审核？", 4));

        assertTrue(response.hasEvidence());
        assertTrue(response.queryExpanded());
        verify(multiQueryRetriever).retrieve(List.of("采购订单如何审核？", "采购订单审核流程"));
    }

    @Test
    void shouldReturnNoEvidenceWithoutAnswerModel() {
        when(multiQueryGenerator.generate(eq("管理员怎么审单？"), isNull()))
                .thenReturn(new MultiQueryResult(List.of("管理员怎么审单？"), "这里的管理员指采购管理员"));
        when(multiQueryRetriever.retrieve(anyList())).thenReturn(List.of());

        KnowledgeRetrievalResult result = createService().retrieveForAgent(request("管理员怎么审单？", 4));

        assertTrue(result.clarification().contains("采购管理员"));
    }

    @Test
    void shouldIgnoreConversationHistoryAndUseOnlyProvidedQueries() {
        when(multiQueryGenerator.generate(eq("那需要几方签字？"), eq(List.of("采购订单验收签字要求"))))
                .thenReturn(new MultiQueryResult(List.of("那需要几方签字？", "采购订单验收签字要求"), null));
        when(multiQueryRetriever.retrieve(anyList())).thenReturn(List.of());
        KnowledgeSearchRequestDTO request = request("那需要几方签字？", 4);
        request.setConversationHistory("用户：采购订单验收流程是什么？");
        request.setAdditionalQueries(List.of("采购订单验收签字要求"));

        createService().retrieveForAgent(request);

        verify(multiQueryGenerator).generate("那需要几方签字？", List.of("采购订单验收签字要求"));
        verify(multiQueryRetriever).retrieve(List.of("那需要几方签字？", "采购订单验收签字要求"));
    }

    @Test
    void shouldRejectTooManyOrOverlongAdditionalQueriesBeforeRetrieval() {
        KnowledgeSearchRequestDTO tooMany = request("库存风险", 4);
        tooMany.setAdditionalQueries(List.of("问题1", "问题2", "问题3"));
        KnowledgeSearchRequestDTO overlong = request("库存风险", 4);
        overlong.setAdditionalQueries(List.of("x".repeat(400)));

        KnowledgeServiceImpl service = new KnowledgeServiceImpl(ingestionService,
                new KnowledgeMultiQueryGenerator(new com.inventory.ai.rag.KnowledgeSearchProperties()),
                multiQueryRetriever, knowledgeReranker);
        assertThrows(BusinessException.class, () -> service.retrieveForAgent(tooMany));
        assertThrows(BusinessException.class, () -> service.retrieveForAgent(overlong));
        verifyNoInteractions(multiQueryRetriever, knowledgeReranker);
    }

    private KnowledgeServiceImpl createService() {
        return new KnowledgeServiceImpl(ingestionService, multiQueryGenerator, multiQueryRetriever,
                knowledgeReranker);
    }

    private KnowledgeSearchRequestDTO request(String question, int topK) {
        KnowledgeSearchRequestDTO request = new KnowledgeSearchRequestDTO();
        request.setQuestion(question);
        request.setTopK(topK);
        return request;
    }

    private Document document(String text) {
        return new Document(text, Map.of("source", "需求文档.md", "section", "采购 > 审核", "chunkIndex", 0));
    }
}
