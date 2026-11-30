package com.inventory.ai.rag;

import org.springframework.ai.document.Document;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

import jakarta.annotation.PreDestroy;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Multi-Query 检索编排：每个变体执行一次混合检索，再跨路 RRF 融合。
 *
 * <p>先做单查询混合（BM25 + 向量 → RRF），再把多查询结果按排名二次 RRF 融合，
 * 得到交给 Rerank 的候选集。多路查询在线程池上并行执行，跨路融合仍保持查询顺序。</p>
 */
@Component
@EnableConfigurationProperties(KnowledgeSearchProperties.class)
public class KnowledgeMultiQueryRetriever {

    private final KnowledgeHybridRetriever hybridRetriever;
    private final KnowledgeRrfFusion rrfFusion;
    private final KnowledgeSearchProperties properties;
    private final Executor executor;

    @Autowired
    public KnowledgeMultiQueryRetriever(KnowledgeHybridRetriever hybridRetriever,
                                        KnowledgeRrfFusion rrfFusion,
                                        KnowledgeSearchProperties properties) {
        this(hybridRetriever, rrfFusion, properties, defaultExecutor(properties));
    }

    /** 测试用构造器：允许注入自定义 Executor，便于断言检索调用。 */
    KnowledgeMultiQueryRetriever(KnowledgeHybridRetriever hybridRetriever,
                                 KnowledgeRrfFusion rrfFusion,
                                 KnowledgeSearchProperties properties,
                                 Executor executor) {
        this.hybridRetriever = hybridRetriever;
        this.rrfFusion = rrfFusion;
        this.properties = properties;
        this.executor = executor;
    }

    /**
     * 对多个检索问句执行混合检索并跨路融合。
     */
    public List<Document> retrieve(List<String> queries) {
        if (queries.isEmpty()) return List.of();
        // 单路查询直接返回混合检索结果：跨路 RRF 在只有一条列表时是恒等变换，
        // 提交线程池再 join 也只是多一次调度开销。
        if (queries.size() == 1) {
            return hybridRetriever.hybridSearch(queries.get(0));
        }
        // 多路查询并行执行，join 时按原顺序收集，保证跨路融合结果顺序稳定
        List<CompletableFuture<List<Document>>> futures = queries.stream()
                .map(query -> CompletableFuture.supplyAsync(
                        () -> hybridRetriever.hybridSearch(query),
                        executor))
                .toList();
        List<List<Document>> perQueryResults = futures.stream()
                .map(CompletableFuture::join)
                .toList();
        return rrfFusion.fuse(perQueryResults, properties.getRrfK(), properties.getMergeTopK());
    }

    @PreDestroy
    void shutdown() {
        if (executor instanceof ExecutorService service) service.shutdown();
    }

    /** 默认多路检索线程池：大小取配置，线程为守护线程避免阻塞应用退出。 */
    private static Executor defaultExecutor(KnowledgeSearchProperties properties) {
        int size = Math.max(1, properties.getParallelQueries());
        return Executors.newFixedThreadPool(size, runnable -> {
            Thread thread = new Thread(runnable, "knowledge-multi-query");
            thread.setDaemon(true);
            return thread;
        });
    }
}
