package com.inventory.ai.rag;
import com.inventory.ai.resilience.ExternalDependencyIsolationExecutor;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;

import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.lenient;

/**
 * 单查询混合检索测试：BM25 与向量两路按 RRF 融合。
 */
@ExtendWith(MockitoExtension.class)
class KnowledgeHybridRetrieverTest {

    @Mock
    private KnowledgeBm25Retriever bm25Retriever;
    @Mock
    private VectorStore vectorStore;
    @Mock private ExternalDependencyIsolationExecutor isolationExecutor;

    private KnowledgeSearchProperties properties;
    private KnowledgeHybridRetriever retriever;

    @BeforeEach
    void setUp() {
        lenient().when(isolationExecutor.executeKnowledgeSearch(any(Supplier.class)))
                .thenAnswer(i -> ((Supplier<?>) i.getArgument(0)).get());
        properties = new KnowledgeSearchProperties();
        properties.setBm25TopK(8);
        properties.setVectorTopK(8);
        properties.setPerQueryTopK(10);
        retriever = new KnowledgeHybridRetriever(bm25Retriever, vectorStore,
                new KnowledgeRrfFusion(), properties, isolationExecutor);
    }

    @Test
    void shouldFuseBm25AndVectorResults() {
        Document a = document("a");
        Document b = document("b");
        Document c = document("c");
        when(bm25Retriever.search(eq("采购审核"), eq(8))).thenReturn(List.of(b, a));
        when(vectorStore.similaritySearch(any(SearchRequest.class)))
                .thenReturn(List.of(a, c));

        List<Document> results = retriever.hybridSearch("采购审核");

        assertEquals(List.of("a", "b", "c"), results.stream().map(Document::getId).toList());
    }

    @Test
    void shouldSearchVectorWithoutKnowledgeGovernanceFilter() {
        when(bm25Retriever.search(eq("采购审核"), eq(8))).thenReturn(List.of());
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of());

        retriever.hybridSearch("采购审核");

        org.mockito.ArgumentCaptor<SearchRequest> captor =
                org.mockito.ArgumentCaptor.forClass(SearchRequest.class);
        verify(vectorStore).similaritySearch(captor.capture());
        assertEquals(null, captor.getValue().getFilterExpression());
    }

    private Document document(String id) {
        return new Document(id, "内容", Map.of());
    }
}
