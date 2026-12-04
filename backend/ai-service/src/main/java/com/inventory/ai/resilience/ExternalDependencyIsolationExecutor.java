package com.inventory.ai.resilience;

import io.github.resilience4j.bulkhead.Bulkhead;
import io.github.resilience4j.bulkhead.BulkheadRegistry;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.reactor.bulkhead.operator.BulkheadOperator;
import io.github.resilience4j.reactor.circuitbreaker.operator.CircuitBreakerOperator;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;

import java.util.function.Supplier;

/**
 * 外部 AI 与知识检索依赖的统一隔离执行器。
 *
 * <p>只包裹模型、Embedding 和 Elasticsearch 等外部调用；业务事务、数据库写入
 * 与状态流转不得通过此组件执行。舱壁先限制并发，只有真正进入下游的调用结果才由
 * 熔断器统计，再交由调用方保留既有降级或转换为稳定的业务异常。</p>
 */
@Component
@RequiredArgsConstructor
public class ExternalDependencyIsolationExecutor {

    private static final String AI_PROVIDER = "aiProvider";
    private static final String KNOWLEDGE_SEARCH = "knowledgeSearch";

    private final CircuitBreakerRegistry circuitBreakerRegistry;
    private final BulkheadRegistry bulkheadRegistry;

    /**
     * 在 AI 提供方隔离区执行模型或 Embedding 调用。
     *
     * @param supplier 外部调用
     * @param <T>      调用返回类型
     * @return 外部调用结果
     */
    public <T> T executeAiProvider(Supplier<T> supplier) {
        return execute(AI_PROVIDER, supplier);
    }

    /**
     * 在 AI 提供方隔离区订阅流式模型调用。
     *
     * @param source 延迟执行的模型响应流
     * @param <T>    响应元素类型
     * @return 受舱壁和熔断器保护的响应流
     */
    public <T> Flux<T> executeAiProvider(Flux<T> source) {
        CircuitBreaker circuitBreaker = circuitBreakerRegistry.circuitBreaker(AI_PROVIDER);
        Bulkhead bulkhead = bulkheadRegistry.bulkhead(AI_PROVIDER);
        return source.transformDeferred(CircuitBreakerOperator.of(circuitBreaker))
                .transformDeferred(BulkheadOperator.of(bulkhead));
    }

    /**
     * 在知识检索隔离区执行 Elasticsearch 调用。
     *
     * @param supplier 外部调用
     * @param <T>      调用返回类型
     * @return 外部调用结果
     */
    public <T> T executeKnowledgeSearch(Supplier<T> supplier) {
        return execute(KNOWLEDGE_SEARCH, supplier);
    }

    /**
     * 按实例名组合 Semaphore Bulkhead 与 CircuitBreaker。
     */
    private <T> T execute(String instanceName, Supplier<T> supplier) {
        Bulkhead bulkhead = bulkheadRegistry.bulkhead(instanceName);
        CircuitBreaker circuitBreaker = circuitBreakerRegistry.circuitBreaker(instanceName);
        Supplier<T> circuitProtected = CircuitBreaker.decorateSupplier(circuitBreaker, supplier);
        return Bulkhead.decorateSupplier(bulkhead, circuitProtected).get();
    }
}
