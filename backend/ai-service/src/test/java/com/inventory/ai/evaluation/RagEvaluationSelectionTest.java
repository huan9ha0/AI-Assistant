package com.inventory.ai.evaluation;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RagEvaluationSelectionTest {

    @Test
    void shouldGenerateFiftyBalancedSelectionsWhenCorpusHasOnlyFiftyChunks() {
        List<RagEvaluationIT.CorpusChunk> corpus = new ArrayList<>();
        for (int source = 1; source <= 5; source++) {
            for (int index = 0; index < 10; index++) {
                corpus.add(new RagEvaluationIT.CorpusChunk(
                        "文档" + source + ".md", "章节", index, "知识内容" + index));
            }
        }

        List<RagEvaluationIT.Selection> selections = new RagEvaluationIT().stableSelections(corpus);

        assertEquals(50, selections.size());
        assertEquals(35, selections.stream().filter(item -> "SINGLE".equals(item.type())).count());
        assertEquals(15, selections.stream().filter(item -> "MULTI".equals(item.type())).count());
        assertTrue(selections.stream().filter(item -> "MULTI".equals(item.type()))
                .allMatch(item -> item.chunks().size() == 2));
        assertEquals(5, selections.stream().filter(item -> "MULTI".equals(item.type()))
                .map(item -> item.chunks().get(0).source()).distinct().count());
    }

    @Test
    void shouldSelectConfiguredCaseIdsOrAllCasesByDefault() {
        RagEvaluationIT evaluation = new RagEvaluationIT();
        List<String> allCaseIds = List.of("RAG-010", "RAG-028", "RAG-050");

        assertEquals(allCaseIds, evaluation.selectCaseIds(allCaseIds, null));
        assertEquals(List.of("RAG-010", "RAG-028"),
                evaluation.selectCaseIds(allCaseIds, "RAG-010,RAG-028"));
    }

    @Test
    void shouldRejectBlankDuplicateOrUnknownConfiguredCaseIds() {
        RagEvaluationIT evaluation = new RagEvaluationIT();
        List<String> allCaseIds = List.of("RAG-010", "RAG-028");

        assertThrows(IllegalArgumentException.class,
                () -> evaluation.selectCaseIds(allCaseIds, "  "));
        assertThrows(IllegalArgumentException.class,
                () -> evaluation.selectCaseIds(allCaseIds, "RAG-010,"));
        assertThrows(IllegalArgumentException.class,
                () -> evaluation.selectCaseIds(allCaseIds, "RAG-010,RAG-010"));
        assertThrows(IllegalArgumentException.class,
                () -> evaluation.selectCaseIds(allCaseIds, "RAG-999"));
    }
}
