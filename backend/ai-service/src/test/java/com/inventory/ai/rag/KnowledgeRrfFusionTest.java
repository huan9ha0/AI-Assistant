package com.inventory.ai.rag;

import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * RRF 融合纯逻辑测试：验证跨路排名融合、单路去重与 topN 截断。
 */
class KnowledgeRrfFusionTest {

    private final KnowledgeRrfFusion fusion = new KnowledgeRrfFusion();

    @Test
    void shouldFuseByReciprocalRank() {
        Document a = document("a");
        Document b = document("b");
        Document c = document("c");
        Document e = document("e");
        // BM25 路：b、a、e；向量路：a、c、b
        List<Document> fused = fusion.fuse(
                List.of(List.of(b, a, e), List.of(a, c, b)), 60, 10);

        // a = 1/61 + 1/62，b = 1/61 + 1/63，c = 1/62，e = 1/63
        assertEquals(List.of("a", "b", "c", "e"),
                fused.stream().map(Document::getId).toList());
    }

    @Test
    void shouldCountDuplicateIdOnceWithinSingleList() {
        Document a = document("a");
        Document other = document("x");

        List<Document> fused = fusion.fuse(List.of(List.of(a, a, other)), 60, 10);

        assertEquals(List.of("a", "x"), fused.stream().map(Document::getId).toList());
    }

    @Test
    void shouldLimitResultCount() {
        Document a = document("a");
        Document b = document("b");
        Document c = document("c");

        List<Document> fused = fusion.fuse(List.of(List.of(a, b, c)), 60, 2);

        assertEquals(List.of("a", "b"), fused.stream().map(Document::getId).toList());
    }

    @Test
    void shouldReturnEmptyWhenNoRankedLists() {
        assertEquals(List.of(), fusion.fuse(List.of(), 60, 10));
    }

    private Document document(String id) {
        return new Document(id, "内容", java.util.Map.of());
    }
}
