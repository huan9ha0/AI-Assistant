package com.inventory.ai.evaluation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.inventory.ai.diagnostics.AiDiagnosticTrace;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class RagEvaluationCostMetricsTest {

    @Test
    void countsModelRequestsIncludingFailedCalls() {
        assertThat(RagRealisticEvaluationIT.modelCalls(trace(0, "model.request", "model.response", "model.request"))).isEqualTo(2);
    }

    @Test
    void returnsUnknownWhenTraceIsTruncated() {
        assertThat(RagRealisticEvaluationIT.modelCalls(trace(1, "model.request"))).isNull();
    }

    @Test
    void acceptsEmptyCompleteTraceAsZeroCalls() {
        assertThat(RagRealisticEvaluationIT.modelCalls(trace(0))).isZero();
    }

    @Test
    void doesNotTreatOldMissingRecordAsZeroWhenAveraging() {
        RagRealisticEvaluationIT.ModelCallStatistics statistics = RagRealisticEvaluationIT.modelCallStatistics(java.util.Arrays.asList(2, null));

        assertThat(statistics.total()).isEqualTo(2);
        assertThat(statistics.recordedCount()).isEqualTo(1);
        assertThat(statistics.average()).isNull();
    }

    @Test
    void averagesAllRecordedCallsIncludingFailedAnswerCases() {
        RagRealisticEvaluationIT.ModelCallStatistics statistics = RagRealisticEvaluationIT.modelCallStatistics(List.of(1, 3));

        assertThat(statistics.average()).isEqualTo(2D);
    }

    @Test
    void retainsOldJsonWithoutModelCallsAsUnknown() throws Exception {
        RagRealisticEvaluationIT.CaseResult result = new ObjectMapper().readValue("""
                {"caseId":"R01","answerMillis":123,"evaluationMillis":456}
                """, RagRealisticEvaluationIT.CaseResult.class);

        assertThat(result.answerMillis()).isEqualTo(123L);
        assertThat(result.modelCalls()).isNull();
    }

    @Test
    void averagesLatencyFromFailedAndSuccessfulAnswers() {
        assertThat(RagRealisticEvaluationIT.averageMillis(List.of(100L, 300L))).isEqualTo(200D);
    }

    private AiDiagnosticTrace.Trace trace(long droppedEvents, String... types) {
        List<AiDiagnosticTrace.Event> events = java.util.stream.IntStream.range(0, types.length)
                .mapToObj(index -> new AiDiagnosticTrace.Event(index + 1L, Instant.EPOCH, types[index], "run", null, Map.of()))
                .toList();
        return new AiDiagnosticTrace.Trace("trace", "测试", events, droppedEvents);
    }
}
