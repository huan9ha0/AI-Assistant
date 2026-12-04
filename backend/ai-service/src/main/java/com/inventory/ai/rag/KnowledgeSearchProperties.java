package com.inventory.ai.rag;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 混合检索与多查询参数。
 *
 * <p>对应 application.yml 中 {@code knowledge.search} 前缀的配置项。
 * 控制 BM25/向量每路召回数、RRF 融合参数、Agent 补充查询数和向量相似度阈值。</p>
 */
@Data
@ConfigurationProperties(prefix = "knowledge.search")
public class KnowledgeSearchProperties {
    /** Elasticsearch 知识索引名，与 spring.ai.vectorstore.elasticsearch.index-name 保持一致。 */
    private String indexName = "inventory-knowledge";
    /** BM25 中文分析器；默认 ik_max_word，失败时自动回退 standard。 */
    private String analyzer = "ik_max_word";
    /** 单查询 BM25 召回数。 */
    private int bm25TopK = 8;
    /** 单查询向量召回数。 */
    private int vectorTopK = 8;
    /** 单查询内 BM25 与向量 RRF 融合后保留的候选数。 */
    private int perQueryTopK = 8;
    /** 多查询跨路 RRF 融合后保留的候选数（交给 Rerank 的规模）。 */
    private int mergeTopK = 10;
    /** RRF 平滑常数 k。 */
    private int rrfK = 60;
    /** Agent 可选补充查询上限，最多2条（主问题固定保留）。 */
    private int queryVariants = 2;
    /** 多路检索并行线程数。 */
    private int parallelQueries = 4;
    /** 向量检索相似度阈值。 */
    private double vectorSimilarityThreshold = 0.6;
}
