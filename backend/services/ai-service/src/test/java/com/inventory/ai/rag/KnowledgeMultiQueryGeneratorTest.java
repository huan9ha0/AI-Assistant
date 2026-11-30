package com.inventory.ai.rag;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.inventory.common.exception.BusinessException;

/** Multi-Query 本地校验与合并逻辑测试（不调用真实模型）。 */
class KnowledgeMultiQueryGeneratorTest {

    private KnowledgeMultiQueryGenerator generator;

    @BeforeEach
    void setUp() {
        KnowledgeSearchProperties properties = new KnowledgeSearchProperties();
        properties.setQueryVariants(2);
        generator = new KnowledgeMultiQueryGenerator(properties);
    }

    @Test
    void shouldUseOnlyPrimaryQueryWhenAdditionalQueriesMissing() {
        assertEquals(List.of("原问题"), generator.generate("  原问题  ", null).queries());
        assertEquals(List.of("原问题"), generator.generate("原问题", List.of()).queries());
    }

    @Test
    void shouldKeepPrimaryFirstAndNormalizeAdditionalQueries() {
        var result = generator.generate("普通用户如何查看采购订单？", List.of(
                "  采购订单如何审核？  ",
                "采购订单如何审核？"
        ));

        assertEquals(List.of(
                "普通用户如何查看采购订单？",
                "采购订单如何审核？"
        ), result.queries());
    }

    @Test
    void shouldFilterBlankAndRoleViolatingAdditionalQueries() {
        assertEquals(List.of("普通用户如何查看采购订单？", "系统用户如何查看采购订单？"),
                generator.generate("普通用户如何查看采购订单？",
                        List.of("系统用户如何查看采购订单？", "销售人员如何查看采购订单？"))
                        .queries());
        assertEquals(List.of("主问题"), generator.generate("主问题", List.of(" ", "主问题")).queries());
    }

    @Test
    void shouldRejectTooManyOrOverlongAdditionalQueries() {
        assertThrows(BusinessException.class,
                () -> generator.generate("主问题", List.of("问题1", "问题2", "问题3")));
        assertThrows(BusinessException.class,
                () -> generator.generate("主问题", List.of("x".repeat(400))));
    }
}
