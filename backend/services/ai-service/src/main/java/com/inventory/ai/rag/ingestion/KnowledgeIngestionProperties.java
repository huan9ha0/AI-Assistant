package com.inventory.ai.rag.ingestion;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 知识重建与切片参数。
 *
 * <p>对应 application.yml 中 {@code knowledge.ingestion} 前缀的配置项，
 * 控制固定知识目录、分块粒度与语义切分阈值。</p>
 */
@Data
@ConfigurationProperties(prefix = "knowledge.ingestion")
public class KnowledgeIngestionProperties {
    /** 手动全量重建扫描的固定知识目录。 */
    private String baseDir = "docs/knowledge";
    /** 单批切片处理数量上限。 */
    private int batchSize = 64;
    /** 单次调用 Embedding API 的最大文档数；DashScope text-embedding-v4 硬限制为 10，留余量取 8。 */
    private int embeddingBatchSize = 8;
    /** 达到该字符数后，段落块才进入语义切分流程。 */
    private int semanticMinCharacters = 1200;
    /** 相邻句子向量相似度低于该阈值时，认为是语义断点。 */
    private double semanticSimilarityThreshold = 0.72;
    /** 相邻句子相似度下降超过该差值时，也视为语义断点。 */
    private double semanticDropThreshold = 0.12;
    /** 单个块允许的最大 token 数，超限用 TokenTextSplitter 兜底再切。 */
    private int tokenLimit = 700;
    /** 短块合并的最小字符数，不足时并入前一块。 */
    private int minChunkCharacters = 160;
    /** 单个文档最多允许生成的块数。 */
    private int maxChunksPerDocument = 20_000;
}
