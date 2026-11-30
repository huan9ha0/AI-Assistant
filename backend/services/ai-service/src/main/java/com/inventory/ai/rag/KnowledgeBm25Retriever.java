package com.inventory.ai.rag;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch.core.SearchRequest;
import co.elastic.clients.elasticsearch.core.SearchResponse;
import co.elastic.clients.elasticsearch.core.search.Hit;
import co.elastic.clients.elasticsearch.core.search.HitsMetadata;
import com.inventory.ai.resilience.ExternalDependencyIsolationExecutor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Elasticsearch BM25 关键词检索。
 *
 * <p>对知识索引的 content 字段执行 match 查询（可配置中文分析器，默认 ik_max_word），
 * 分析器不可用（如 IK 插件未安装）时自动回退 standard。</p>
 */
@Slf4j
@Component
@EnableConfigurationProperties(KnowledgeSearchProperties.class)
public class KnowledgeBm25Retriever {

    /** ES 响应源码的泛型类型，用于反序列化为 Map。 */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static final Class<Map<String, Object>> MAP_TYPE = (Class) Map.class;

    private final ElasticsearchClient client;
    private final KnowledgeSearchProperties properties;
    private final ExternalDependencyIsolationExecutor isolationExecutor;

    public KnowledgeBm25Retriever(
            @Qualifier("knowledgeElasticsearchClient") ElasticsearchClient client,
            KnowledgeSearchProperties properties,
            ExternalDependencyIsolationExecutor isolationExecutor) {
        this.client = client;
        this.properties = properties;
        this.isolationExecutor = isolationExecutor;
    }

    /**
     * 执行一次 BM25 检索。
     *
     * @param query              检索问句
     * @param topK               召回数
     * @return 按相关度降序的知识片段
     */
    public List<Document> search(String query, int topK) {
        try {
            return execute(query, topK, properties.getAnalyzer());
        } catch (co.elastic.clients.elasticsearch._types.ElasticsearchException exception) {
            // IK 插件未安装或索引未配置该分析器时，降级为 standard 重试一次
            log.warn("BM25 检索使用 {} 分析器失败，回退 standard，reason={}",
                    properties.getAnalyzer(), exception.getClass().getSimpleName());
            return execute(query, topK, "standard");
        }
    }

    /**
     * 构造 BM25 检索请求：content 字段 match。
     */
    SearchRequest buildRequest(String query, int topK, String analyzer) {
        return SearchRequest.of(request -> request
                .index(properties.getIndexName())
                .size(topK)
                .source(source -> source.filter(filter -> filter.excludes(List.of("embedding"))))
                .query(queryBuilder -> queryBuilder.bool(bool -> {
                    bool.must(match -> match.match(matchQuery -> matchQuery
                            .field("content").query(query).analyzer(analyzer)));
                    return bool;
                })));
    }

    /**
     * 把 ES 命中转换为 Spring AI Document（text + 元数据 + 分数）。
     */
    Document toDocument(Hit<Map<String, Object>> hit) {
        Map<String, Object> source = hit.source();
        if (source == null) return null;
        String text = source.get("content") == null ? "" : source.get("content").toString();
        Object metadataValue = source.get("metadata");
        @SuppressWarnings("unchecked")
        Map<String, Object> metadata = metadataValue instanceof Map<?, ?> map
                ? (Map<String, Object>) map : Map.of();
        return new Document(hit.id(), text, metadata);
    }

    private List<Document> execute(String query, int topK, String analyzer) {
        SearchRequest request = buildRequest(query, topK, analyzer);
        SearchResponse<Map<String, Object>> response = isolationExecutor.executeKnowledgeSearch(
                () -> {
                    try {
                        return client.search(request, MAP_TYPE);
                    } catch (IOException exception) {
                        throw new IllegalStateException("BM25 检索失败", exception);
                    }
                });
        HitsMetadata<Map<String, Object>> hits = response.hits();
        List<Document> documents = new ArrayList<>();
        for (Hit<Map<String, Object>> hit : hits.hits()) {
            Document document = toDocument(hit);
            if (document != null) documents.add(document);
        }
        return documents;
    }
}
