package com.inventory.ai.rag;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.inventory.ai.resilience.ExternalDependencyIsolationExecutor;
import io.github.resilience4j.bulkhead.BulkheadRegistry;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class KnowledgeRerankerTest {

    private final List<Document> candidates = IntStream.range(0, 6)
            .mapToObj(i -> new Document("候选片段 " + i))
            .toList();

    @Test
    void withoutGatewayKeepsHybridOrderAndDoesNotTouchTheProviderCircuitBreaker() {
        var isolation = mock(ExternalDependencyIsolationExecutor.class);
        var properties = new KnowledgeRerankProperties();
        properties.setApiKey("test-key");
        var client = new DashScopeRerankClient(RestClient.builder(), properties, new ObjectMapper(), isolation);

        assertThat(new KnowledgeReranker(client).rerank("库存", candidates, 2))
                .containsExactly(candidates.get(0), candidates.get(1));
        verifyNoInteractions(isolation);
    }

    @Test
    void configuredGatewayStillReranksCandidates() {
        var builder = RestClient.builder();
        var server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://rerank.example.test/api/v1/services/rerank/text-rerank/text-rerank"))
                .andExpect(method(POST))
                .andRespond(withSuccess("""
                        {"output":{"results":[
                          {"index":4,"relevance_score":0.8},{"index":2,"relevance_score":0.9}
                        ]}}
                        """, APPLICATION_JSON));
        var properties = new KnowledgeRerankProperties();
        properties.setBaseUrl("https://rerank.example.test");
        properties.setApiKey("test-key");
        var isolation = new ExternalDependencyIsolationExecutor(
                CircuitBreakerRegistry.ofDefaults(), BulkheadRegistry.ofDefaults());
        var client = new DashScopeRerankClient(builder, properties, new ObjectMapper(), isolation);

        assertThat(new KnowledgeReranker(client).rerank("库存", candidates, 2))
                .containsExactly(candidates.get(2), candidates.get(4));
        server.verify();
    }
}
