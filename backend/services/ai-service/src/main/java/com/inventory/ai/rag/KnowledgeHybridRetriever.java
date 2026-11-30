package com.inventory.ai.rag;

import com.inventory.ai.resilience.ExternalDependencyIsolationExecutor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.function.Supplier;

/**
 * 单查询混合检索：BM25 关键词 + 语义向量 → RRF 融合。
 *
 * <p>结果按稳定切片 ID 对齐去重，
 * 用 {@link KnowledgeRrfFusion} 融合后返回单查询候选。</p>
 */
@Component
@Slf4j
@EnableConfigurationProperties(KnowledgeSearchProperties.class)
public class KnowledgeHybridRetriever {

    private final KnowledgeBm25Retriever bm25Retriever;
    private final VectorStore vectorStore;
    private final KnowledgeRrfFusion rrfFusion;
    private final KnowledgeSearchProperties properties;
    private final ExternalDependencyIsolationExecutor isolationExecutor;

    public KnowledgeHybridRetriever(KnowledgeBm25Retriever bm25Retriever,
                                    VectorStore vectorStore,
                                    KnowledgeRrfFusion rrfFusion,
                                    KnowledgeSearchProperties properties,
                                    ExternalDependencyIsolationExecutor isolationExecutor) {
        this.bm25Retriever = bm25Retriever;
        this.vectorStore = vectorStore;
        this.rrfFusion = rrfFusion;
        this.properties = properties;
        this.isolationExecutor = isolationExecutor;
    }

    /**
     * 对单个检索问句执行混合检索并 RRF 融合。
     *
     * <p>BM25 与向量顺序执行，不再额外并行：BM25 通常 10~20ms，而向量检索的耗时
     * 由 embedding 调用主导（数百毫秒），并行只能省下 BM25 那一点时间，
     * 却要多占用一个线程池并让池内线程等待另一个池，属于负收益。</p>
     */
    public List<Document> hybridSearch(String query) {
        List<Document> bm25Hits = safeSearch("BM25", query,
                () -> bm25Retriever.search(query, properties.getBm25TopK()));
        List<Document> vectorHits = safeSearch("向量", query, () -> vectorSearch(query));
        return rrfFusion.fuse(List.of(bm25Hits, vectorHits),
                properties.getRrfK(), properties.getPerQueryTopK());
    }

    /** 执行单条检索通道；失败时降级为空结果，保留另一通道的输出。 */
    private List<Document> safeSearch(String channel, String query, Supplier<List<Document>> search) {
        try {
            return search.get();
        } catch (RuntimeException exception) {
            log.warn("{}检索通道不可用，保留另一通道结果，query={}", channel, query, exception);
            return List.of();
        }
    }

    /**
     * 向量检索：query 编码 + knn。
     */
    private List<Document> vectorSearch(String query) {
        SearchRequest.Builder builder = SearchRequest.builder()
                .query(query)
                .topK(properties.getVectorTopK())
                .similarityThreshold(properties.getVectorSimilarityThreshold());
        return isolationExecutor.executeKnowledgeSearch(
                () -> vectorStore.similaritySearch(builder.build())
        );
    }

}
