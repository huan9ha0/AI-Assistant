package com.inventory.ai.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.inventory.ai.rag.KnowledgeRetrievalResult;
import com.inventory.ai.service.KnowledgeService;
import com.inventory.common.exception.BusinessException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class KnowledgeSearchToolTest {
    @Mock private KnowledgeService knowledgeService;

    @Test
    void trimsQuestionAndUsesAgentRetrieval() {
        KnowledgeRetrievalResult expected = new KnowledgeRetrievalResult(
                "库存风险", "库存风险", false, true, "有依据", null, java.util.List.of());
        when(knowledgeService.retrieveForAgent(argThat(request ->
                "库存风险".equals(request.getQuestion()) && request.getTopK() == 4)))
                .thenReturn(expected);

        assertEquals(expected, new KnowledgeSearchTool(knowledgeService).search("  库存风险  "));
        verify(knowledgeService).retrieveForAgent(argThat(request -> "库存风险".equals(request.getQuestion())));
    }

    @Test
    void passesAdditionalQueriesForLocalValidation() {
        KnowledgeRetrievalResult expected = new KnowledgeRetrievalResult(
                "库存风险", "库存风险", true, true, "有依据", null, List.of());
        when(knowledgeService.retrieveForAgent(argThat(request ->
                List.of("  安全库存  ", "缺货风险").equals(request.getAdditionalQueries()))))
                .thenReturn(expected);

        assertEquals(expected, new KnowledgeSearchTool(knowledgeService).search(
                "库存风险", List.of("  安全库存  ", "缺货风险")));
    }

    @Test
    void springToolCallbackAcceptsLegacyJsonAndPublishesOptionalField() throws Exception {
        KnowledgeRetrievalResult expected = new KnowledgeRetrievalResult(
                "库存风险", "库存风险", false, false, "无依据", null, List.of());
        when(knowledgeService.retrieveForAgent(argThat(request ->
                "库存风险".equals(request.getQuestion()) && request.getAdditionalQueries() == null)))
                .thenReturn(expected);
        var callback = MethodToolCallbackProvider.builder()
                .toolObjects(new KnowledgeSearchTool(knowledgeService))
                .build()
                .getToolCallbacks()[0];

        callback.call("{\"question\":\"库存风险\"}");

        JsonNode schema = new ObjectMapper().readTree(callback.getToolDefinition().inputSchema());
        assertTrue(schema.path("properties").has("additionalQueries"));
        assertFalse(schema.path("required").toString().contains("additionalQueries"));
        verify(knowledgeService).retrieveForAgent(argThat(request ->
                "库存风险".equals(request.getQuestion()) && request.getAdditionalQueries() == null));
    }

    @Test
    void rejectsBlankOrOverlongQuestion() {
        KnowledgeSearchTool tool = new KnowledgeSearchTool(knowledgeService);
        assertThrows(BusinessException.class, () -> tool.search(" "));
        assertThrows(BusinessException.class, () -> tool.search("x".repeat(501)));
    }
}
