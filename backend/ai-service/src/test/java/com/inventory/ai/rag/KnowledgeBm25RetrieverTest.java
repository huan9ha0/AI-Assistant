package com.inventory.ai.rag;

import com.inventory.ai.resilience.ExternalDependencyIsolationExecutor;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch.core.search.Hit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.document.Document;

import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;

/**
 * BM25 检索器测试：请求构造（分析器/过滤条件）与 ES 命中到 Document 的映射。
 */
@ExtendWith(MockitoExtension.class)
class KnowledgeBm25RetrieverTest {

    @Mock
    private ElasticsearchClient client;
    @Mock private ExternalDependencyIsolationExecutor isolationExecutor;

    private KnowledgeBm25Retriever retriever;

    @BeforeEach
    void setUp() {
        lenient().when(isolationExecutor.executeKnowledgeSearch(any(Supplier.class))).thenAnswer(i -> ((Supplier<?>) i.getArgument(0)).get());
        retriever = new KnowledgeBm25Retriever(client, new KnowledgeSearchProperties(), isolationExecutor);
    }

    @Test
    void shouldBuildRequestWithAnalyzer() {
        co.elastic.clients.elasticsearch.core.SearchRequest request =
                retriever.buildRequest("采购订单审核", 10, "ik_max_word");

        String json = request.toString();
        assertTrue(json.contains("\"content\""));
        assertTrue(json.contains("ik_max_word"));
        assertTrue(json.contains("\"size\":10"));
    }

    @Test
    void shouldBuildRequestWithoutKnowledgeGovernanceFilters() {
        co.elastic.clients.elasticsearch.core.SearchRequest request =
                retriever.buildRequest("查询", 5, "standard");

        String json = request.toString();
        assertTrue(json.contains("\"content\""));
        assertFalse(json.contains("metadata.generationId"));
        assertFalse(json.contains("metadata.documentType"));
    }

    @Test
    void shouldMapHitToDocument() {
        Map<String, Object> source = Map.of(
                "content", "采购订单审核流程",
                "metadata", Map.of("source", "采购规则.md", "section", "采购 > 审核",
                        "chunkIndex", 1)
        );
        Hit<Map<String, Object>> hit = Hit.<Map<String, Object>>of(builder -> builder
                .index("inventory-knowledge").id("chunk-1").source(source).score(1.2));

        Document document = retriever.toDocument(hit);

        assertNotNull(document);
        assertEquals("chunk-1", document.getId());
        assertEquals("采购订单审核流程", document.getText());
        assertEquals("采购规则.md", document.getMetadata().get("source"));
    }
}
