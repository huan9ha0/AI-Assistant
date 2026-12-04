package com.inventory.ai.evaluation;

import com.inventory.ai.rag.KnowledgeRetrievalResult;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RealisticEvidenceMetricCalculatorTest {

    @Test
    void shouldCountDuplicatedSupportingChunksOnlyOnce() {
        var requirement = requirement("规则.md", "冻结库存");
        var metrics = RealisticEvidenceMetricCalculator.calculate(List.of(requirement),
                List.of(evidence("规则.md", "冻结库存"), evidence("规则.md", "冻结库存")), 4);
        assertEquals(1, metrics.matchedCount());
        assertEquals(1D, metrics.recall());
    }

    @Test
    void shouldOnlyUseFirstTopFourEvidence() {
        var metrics = RealisticEvidenceMetricCalculator.calculate(List.of(requirement("规则.md", "命中词")),
                List.of(evidence("规则.md", "无"), evidence("规则.md", "无"), evidence("规则.md", "无"),
                        evidence("规则.md", "无"), evidence("规则.md", "命中词")), 4);
        assertEquals(0D, metrics.hit());
    }

    @Test
    void shouldReturnPartialRecallForCrossDocumentQuestion() {
        var metrics = RealisticEvidenceMetricCalculator.calculate(
                List.of(requirement("甲.md", "审批"), requirement("乙.md", "库存")),
                List.of(evidence("甲.md", "审批")), 4);
        assertEquals(0.5D, metrics.recall());
    }

    @Test
    void shouldReturnZeroWhenRequiredEvidenceIsMissing() {
        var metrics = RealisticEvidenceMetricCalculator.calculate(List.of(requirement("规则.md", "必须词")),
                List.of(evidence("其他.md", "必须词")), 4);
        assertEquals(0D, metrics.recall());
    }

    @Test
    void shouldNormalizeWhitespaceAndCase() {
        var metrics = RealisticEvidenceMetricCalculator.calculate(List.of(requirement("规则.md", "待 确 认")),
                List.of(evidence("规则.md", "状态为待确认")), 4);
        assertEquals(1D, metrics.recall());
    }

    @Test
    void shouldMatchAlternativeDocumentAsTheSameRequirement() {
        var requirement = new RealisticEvidenceMetricCalculator.Requirement("主规则.md", List.of("冻结库存"),
                List.of(new RealisticEvidenceMetricCalculator.EvidenceAlternative("等价规则.md", List.of("库存冻结"))));
        var metrics = RealisticEvidenceMetricCalculator.calculate(List.of(requirement),
                List.of(evidence("等价规则.md", "库存冻结"), evidence("主规则.md", "冻结库存")), 4);
        assertEquals(1, metrics.matchedCount());
        assertEquals(1D, metrics.recall());
    }

    @Test
    void shouldNotMatchAlternativeWhenNotAllTermsExist() {
        var requirement = new RealisticEvidenceMetricCalculator.Requirement("主规则.md", List.of("冻结库存"),
                List.of(new RealisticEvidenceMetricCalculator.EvidenceAlternative("等价规则.md", List.of("库存", "事务"))));
        var metrics = RealisticEvidenceMetricCalculator.calculate(List.of(requirement),
                List.of(evidence("等价规则.md", "库存变更")), 4);
        assertEquals(0D, metrics.hit());
        assertEquals(0D, metrics.recall());
    }

    private RealisticEvidenceMetricCalculator.Requirement requirement(String source, String term) {
        return new RealisticEvidenceMetricCalculator.Requirement(source, List.of(term));
    }

    private KnowledgeRetrievalResult.Evidence evidence(String source, String content) {
        return new KnowledgeRetrievalResult.Evidence(source, "", 0, null, content);
    }
}
