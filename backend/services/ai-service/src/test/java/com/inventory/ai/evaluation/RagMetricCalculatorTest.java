package com.inventory.ai.evaluation;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RagMetricCalculatorTest {

    @Test
    void shouldCalculateHitAndFullRecall() {
        RagMetricCalculator.Metrics metrics = RagMetricCalculator.calculate(
                List.of(key(1)), List.of(key(9), key(1)), 3);
        assertEquals(1D, metrics.hit());
        assertEquals(1D, metrics.recall());
    }

    @Test
    void shouldCalculatePartialRecallForMultipleGoldChunks() {
        RagMetricCalculator.Metrics metrics = RagMetricCalculator.calculate(
                List.of(key(1), key(2)), List.of(key(2), key(9)), 3);
        assertEquals(1D, metrics.hit());
        assertEquals(0.5D, metrics.recall());
    }

    @Test
    void shouldDeduplicateRetrievedChunksBeforeCalculating() {
        RagMetricCalculator.Metrics metrics = RagMetricCalculator.calculate(
                List.of(key(1), key(2)), List.of(key(1), key(1), key(2)), 2);
        assertEquals(1D, metrics.recall());
    }

    @Test
    void shouldReturnZeroForEmptyRetrieval() {
        RagMetricCalculator.Metrics metrics = RagMetricCalculator.calculate(
                List.of(key(1)), List.of(), 4);
        assertEquals(0D, metrics.hit());
        assertEquals(0D, metrics.recall());
    }

    @Test
    void shouldRejectNonPositiveK() {
        assertThrows(IllegalArgumentException.class,
                () -> RagMetricCalculator.calculate(List.of(key(1)), List.of(), 0));
    }

    @Test
    void shouldRejectEmptyOrDuplicateGoldChunks() {
        assertThrows(IllegalArgumentException.class,
                () -> RagMetricCalculator.calculate(List.of(), List.of(), 1));
        assertThrows(IllegalArgumentException.class,
                () -> RagMetricCalculator.calculate(List.of(key(1), key(1)), List.of(), 1));
    }

    private RagChunkKey key(int index) {
        return new RagChunkKey("测试文档.md", index);
    }
}
