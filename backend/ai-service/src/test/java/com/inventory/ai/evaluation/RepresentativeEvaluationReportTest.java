package com.inventory.ai.evaluation;

import com.inventory.ai.diagnostics.AiDiagnosticTrace;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 离线验证轻量入口和报告，不请求模型或基础组件。 */
class RepresentativeEvaluationReportTest {
    @Test
    void shouldSelectAllOrExplicitCasesAndRejectSilentOmissions() {
        List<String> ids = List.of("Q13", "Q37", "R01");
        assertThat(RepresentativeAgentTraceIT.selectCaseIds(ids, "")).isEqualTo(ids);
        assertThat(RepresentativeAgentTraceIT.selectCaseIds(ids, " Q37 , R01 ")).containsExactly("Q37", "R01");
        for (String invalid : List.of(" ", "Q13,", "Q13,Q13", "Q13,Q999")) {
            assertThatThrownBy(() -> RepresentativeAgentTraceIT.selectCaseIds(ids, invalid))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void shouldNotTreatAnAnswerAsQualityPass() {
        String report = RepresentativeAgentTraceIT.renderReport(List.of("Q13"),
                List.of(result("Q13", "错误答复也不能自动通过", null, null)));
        assertThat(report).contains("待人工复核", "复核结论：待填写", "已记录 1 / 1 题", "2 / 1", "1.25");
        assertThat(report).doesNotContain("| 通过 |", "通过率", "平均相关性");
    }

    @Test
    void shouldDistinguishFailureEmptyAnswerAndUnfinishedCases() {
        String report = RepresentativeAgentTraceIT.renderReport(List.of("Q13", "Q37", "R01"), List.of(
                result("Q13", null, "网络失败", null), result("Q37", " ", null, null)));
        assertThat(report).contains("已记录 2 / 3 题", "| Q13 | 执行失败", "| Q37 | 执行失败", "| R01 | 未完成");
        assertThat(report).doesNotContain("| 待人工复核 |");
    }

    @Test
    void shouldIncludeJavaRetriesAndKeepMultilineAnswersReadable() {
        try (AiDiagnosticTrace.Session session = AiDiagnosticTrace.open("离线报告测试")) {
            session.record("agent.tool.retry", java.util.Map.of("attempt", 2));
            String report = RepresentativeAgentTraceIT.renderReport(List.of("R03"),
                    List.of(result("R03", "第一行|值\n<script>第二行", null, session.snapshot())));
            assertThat(report).contains("2 / 2", "第一行\\|值<br>&lt;script&gt;第二行");
            assertThat(report).doesNotContain("<script>");
        }
    }

    private RepresentativeAgentTraceIT.CaseResult result(String id, String answer, String failure,
                                                        AiDiagnosticTrace.Trace trace) {
        return new RepresentativeAgentTraceIT.CaseResult(id, "固定问题", 2L, answer, failure,
                1250L, 1, 2, 1, 1, 0, "固定trace", "http://localhost:3001/trace", trace);
    }
}
