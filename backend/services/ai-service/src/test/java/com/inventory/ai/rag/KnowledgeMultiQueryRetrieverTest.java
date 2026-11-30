package com.inventory.ai.rag;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.document.Document;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Multi-Query 检索编排测试：每个变体执行混合检索后跨路融合。
 */
@ExtendWith(MockitoExtension.class)
class KnowledgeMultiQueryRetrieverTest {

    @Mock
    private KnowledgeHybridRetriever hybridRetriever;

    private KnowledgeMultiQueryRetriever retriever;

    @BeforeEach
    void setUp() {
        retriever = new KnowledgeMultiQueryRetriever(hybridRetriever,
                new KnowledgeRrfFusion(), new KnowledgeSearchProperties());
    }

    @Test
    void shouldRunHybridSearchForEveryQueryAndFuse() {
        Document a = document("a");
        Document b = document("b");
        Document c = document("c");
        when(hybridRetriever.hybridSearch(eq("原句"))).thenReturn(List.of(a));
        when(hybridRetriever.hybridSearch(eq("变体1"))).thenReturn(List.of(b, c));

        List<Document> results = retriever.retrieve(List.of("原句", "变体1"));

        verify(hybridRetriever).hybridSearch(eq("原句"));
        verify(hybridRetriever).hybridSearch(eq("变体1"));
        assertEquals(List.of("a", "b", "c"), results.stream().map(Document::getId).toList());
    }

    @Test
    void shouldReturnEmptyWhenNoQueries() {
        List<Document> results = retriever.retrieve(List.of());

        assertEquals(List.of(), results);
        verify(hybridRetriever, never())
                .hybridSearch(anyString());
    }

    private Document document(String id) {
        return new Document(id, "内容", Map.of());
    }
}
