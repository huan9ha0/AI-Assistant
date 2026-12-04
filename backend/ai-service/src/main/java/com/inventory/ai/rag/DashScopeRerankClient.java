package com.inventory.ai.rag;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.inventory.ai.resilience.ExternalDependencyIsolationExecutor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.util.Comparator;
import java.util.List;

/**
 * qwen3-rerank 文本重排客户端（DashScope 百炼 MaaS 业务空间网关）。
 *
 * <p>qwen3-rerank 只在 {@code https://{业务空间ID}.cn-beijing.maas.aliyuncs.com} 这类
 * 业务空间网关上提供，经典的 {@code dashscope.aliyuncs.com} 域名不支持（一律返回
 * HTTP 400 "Required body invalid"），因此本客户端不走 Spring AI 的 ChatClient，
 * 而是直接以 DashScope 原生 REST 接口调用。</p>
 *
 * <p>HTTP 调用（连接/读取超时）复用 Boot 的 {@link RestClient.Builder}，
 * 与 Spring AI 的 DeepSeek/Embedding 调用同享 ExternalHttpClientConfig 注入的超时。</p>
 */
@Slf4j
@Component
@EnableConfigurationProperties(KnowledgeRerankProperties.class)
public class DashScopeRerankClient {

    /** DashScope 原生文本重排 REST 路径。 */
    private static final String RERANK_PATH =
            "/api/v1/services/rerank/text-rerank/text-rerank";

    private final RestClient restClient;
    private final KnowledgeRerankProperties properties;
    private final ObjectMapper objectMapper;
    private final ExternalDependencyIsolationExecutor isolationExecutor;

    public DashScopeRerankClient(
            RestClient.Builder restClientBuilder,
            KnowledgeRerankProperties properties,
            ObjectMapper objectMapper,
            ExternalDependencyIsolationExecutor isolationExecutor
    ) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.isolationExecutor = isolationExecutor;
        this.restClient = restClientBuilder.clone()
                .baseUrl(properties.getBaseUrl())
                .build();
    }

    boolean isConfigured() {
        return StringUtils.hasText(properties.getBaseUrl()) && StringUtils.hasText(properties.getApiKey());
    }

    /**
     * 调用 qwen3-rerank 按与 query 的相关性对候选文档重排。
     *
     * @param documents 候选文本（顺序即原始顺序，索引 0 起）
     * @param topN      需要的最多结果数，服务端返回该数量的最优片段
     * @return 按相关性降序排列的候选索引（0 起），至多 topN 个；
     *         调用或解析失败时抛异常，由上层决定是否回退原顺序
     */
    public List<Integer> rerank(String question, List<String> documents, int topN) {
        if (documents.isEmpty()) {
            return List.of();
        }
        // HTTP 调用放入 AI 提供方隔离区：快速失败且计入熔断统计
        String rawResponse = isolationExecutor.executeAiProvider(
                () -> post(question, documents));
        return parse(rawResponse).stream()
                .limit(topN)
                .toList();
    }

    /**
     * 发送原生 REST 请求并返回原始响应体；非 2xx 抛出带状态码/响应体的异常。
     */
    private String post(String question, List<String> documents) {
        String json = toRequestJson(question, documents);
        log.debug("qwen3-rerank 请求：documents.size()={}", documents.size());
        try {
            return restClient.post()
                    .uri(RERANK_PATH)
                    .contentType(MediaType.APPLICATION_JSON)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + properties.getApiKey())
                    .body(json)
                    .retrieve()
                    .body(String.class);
        } catch (RestClientResponseException exception) {
            String body = exception.getResponseBodyAsString();
            String excerpt = body == null ? "" : body.length() > 500 ? body.substring(0, 500) : body;
            log.warn("qwen3-rerank 调用失败，HTTP {}：{}",
                    exception.getStatusCode().value(), excerpt);
            throw exception;
        }
    }

    private String toRequestJson(String question, List<String> documents) {
        try {
            return objectMapper.writeValueAsString(
                    new RerankRequest(properties.getModel(),
                            new Input(question, documents),
                            new Parameters(documents.size())));
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("序列化 qwen3-rerank 请求失败", exception);
        }
    }

    /**
     * 解析响应 output.results，按相关性分数降序返回候选索引。
     */
    private List<Integer> parse(String rawResponse) {
        try {
            RerankResponse response = objectMapper.readValue(rawResponse, RerankResponse.class);
            List<Result> results = response.output() == null
                    ? List.of() : response.output().results();
            if (results == null || results.isEmpty()) {
                log.warn("qwen3-rerank 返回空结果");
                return List.of();
            }
            List<Integer> ranked = results.stream()
                    .sorted(Comparator.comparingDouble(Result::relevanceScore).reversed())
                    .map(Result::index)
                    .toList();
            log.debug("qwen3-rerank 返回候选排序：{}", ranked);
            return ranked;
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("解析 qwen3-rerank 响应失败", exception);
        }
    }

    /** 请求体 DTO。 */
    private record RerankRequest(
            @JsonProperty("model") String model,
            @JsonProperty("input") Input input,
            @JsonProperty("parameters") Parameters parameters
    ) {
    }

    private record Input(
            @JsonProperty("query") String query,
            @JsonProperty("documents") List<String> documents
    ) {
    }

    private record Parameters(@JsonProperty("top_n") int topN) {
    }

    /** 响应体 DTO。 */
    private record RerankResponse(@JsonProperty("output") Output output) {
    }

    private record Output(@JsonProperty("results") List<Result> results) {
    }

    private record Result(
            @JsonProperty("index") int index,
            @JsonProperty("relevance_score") double relevanceScore
    ) {
    }
}
