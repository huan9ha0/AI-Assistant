package com.inventory.ai.diagnostics;

import io.opentelemetry.sdk.common.CompletableResultCode;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.export.SpanExporter;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

class LangfuseTraceExporterTest {

    @Test
    void shouldKeepDefaultDisabledWithoutCreatingExportedSpan() {
        RecordingSpanExporter recording = new RecordingSpanExporter(0);
        LangfuseTraceExporter exporter = new LangfuseTraceExporter(new LangfuseProperties(), recording);

        assertThat(exporter.isConfigured()).isFalse();
        assertThatCode(() -> exporter.export(trace(List.of()))).doesNotThrowAnyException();
        exporter.close();

        assertThat(recording.spans()).isEmpty();
    }

    @Test
    void shouldExportSpanTreeGenerationInputOutputTokensAndFailure() {
        RecordingSpanExporter recording = new RecordingSpanExporter(5);
        LangfuseTraceExporter exporter = new LangfuseTraceExporter(enabledProperties(), recording);
        Instant start = Instant.parse("2026-10-03T01:00:00Z");
        List<AiDiagnosticTrace.Event> events = List.of(
                event(1, start, "chat.request", null, null, Map.of("conversationId", "conversation-1")),
                event(2, start.plusMillis(5), "agent.run.start", "run-1", null,
                        Map.of("runId", "run-1", "step", 2, "attempt", 1)),
                event(3, start.plusMillis(10), "model.request", "run-1", null, Map.of(
                        "callId", "call-1", "messages", List.of(Map.of("role", "USER", "text", "问题")),
                        "model", "test-model", "temperature", 0.2, "maxTokens", 128)),
                event(4, start.plusMillis(20), "model.response", "run-1", null, Map.of(
                        "callId", "call-1", "output", "回答", "status", "failure", "error", "调用失败",
                        "inputTokens", 12, "outputTokens", 34)),
                event(5, start.plusMillis(30), "agent.run.end", "run-1", null, Map.of("status", "SUCCESS", "elapsedMillis", 25L)),
                event(6, start.plusMillis(40), "chat.answer", null, null, Map.of("answer", "最终回答"))
        );

        exporter.export(trace(events));
        exporter.close();

        assertThat(recording.await(5)).isTrue();
        List<SpanData> spans = recording.spans();
        assertThat(spans).hasSize(5);
        SpanData root = spans.stream().filter(span -> "AI对话".equals(span.getName())).findFirst().orElseThrow();
        SpanData generation = spans.stream().filter(span -> "模型调用".equals(span.getName())).findFirst().orElseThrow();
        SpanData agent = spans.stream().filter(span -> "agent.run".equals(span.getName())).findFirst().orElseThrow();
        assertThat(root.getTraceId()).isEqualTo("123e4567e89b12d3a456426614174000");
        assertThat(root.getAttributes().get(attribute("langfuse.trace.name"))).isEqualTo("AI对话");
        assertThat(root.getAttributes().get(attribute("langfuse.session.id"))).isEqualTo("conversation-1");
        assertThat(root.getAttributes().get(attribute("langfuse.trace.metadata.conversation_id"))).isEqualTo("conversation-1");
        assertThat(root.getAttributes().get(attribute("langfuse.observation.output"))).contains("最终回答");
        assertThat(root.getStatus().getStatusCode().name()).isEqualTo("ERROR");
        assertThat(generation.getParentSpanId()).isEqualTo(agent.getSpanId());
        assertThat(generation.getAttributes().get(attribute("langfuse.observation.type"))).isEqualTo("generation");
        assertThat(generation.getAttributes().get(attribute("langfuse.observation.input"))).contains("问题");
        assertThat(generation.getAttributes().get(attribute("langfuse.observation.output"))).contains("回答");
        assertThat(generation.getAttributes().get(attribute("langfuse.observation.usage_details")))
                .contains("input", "12", "output", "34");
        assertThat(generation.getAttributes().get(io.opentelemetry.api.common.AttributeKey.longKey("gen_ai.usage.input_tokens")))
                .isEqualTo(12L);
        assertThat(generation.getAttributes().get(io.opentelemetry.api.common.AttributeKey.longKey("gen_ai.usage.output_tokens")))
                .isEqualTo(34L);
        assertThat(generation.getAttributes().get(attribute("langfuse.observation.metadata.call_id"))).isEqualTo("call-1");
        assertThat(generation.getAttributes().get(attribute("langfuse.observation.metadata.run_id"))).isEqualTo("run-1");
        assertThat(generation.getAttributes().get(attribute("langfuse.observation.metadata.step"))).isEqualTo("2");
        assertThat(generation.getAttributes().get(attribute("langfuse.observation.metadata.attempt"))).isEqualTo("1");
        assertThat(generation.getStatus().getStatusCode().name()).isEqualTo("ERROR");
    }

    @Test
    void shouldFailOpenWhenExporterFails() {
        LangfuseTraceExporter exporter = new LangfuseTraceExporter(enabledProperties(), new FailingSpanExporter());

        assertThatCode(() -> exporter.export(trace(List.of(event(1, Instant.now(), "knowledge.retrieve.completed", null, null,
                Map.of("result", "ok")))))).doesNotThrowAnyException();
        assertThatCode(exporter::close).doesNotThrowAnyException();
    }

    private static LangfuseProperties enabledProperties() {
        LangfuseProperties properties = new LangfuseProperties();
        properties.setEnabled(true);
        properties.setBaseUrl("http://localhost:3001");
        properties.setPublicKey("public-key");
        properties.setSecretKey("secret-key");
        properties.setProjectId("inventory-ai");
        return properties;
    }

    private static AiDiagnosticTrace.Trace trace(List<AiDiagnosticTrace.Event> events) {
        return new AiDiagnosticTrace.Trace("123e4567-e89b-12d3-a456-426614174000", "test", events, 0);
    }

    private static AiDiagnosticTrace.Event event(long sequence, Instant timestamp, String type, String spanId,
                                                  String parentSpanId, Map<String, Object> fields) {
        return new AiDiagnosticTrace.Event(sequence, timestamp, type, spanId, parentSpanId, fields);
    }

    private static io.opentelemetry.api.common.AttributeKey<String> attribute(String key) {
        return io.opentelemetry.api.common.AttributeKey.stringKey(key);
    }

    private static final class RecordingSpanExporter implements SpanExporter {
        private final List<SpanData> spans = new ArrayList<>();
        private final CountDownLatch exported;

        private RecordingSpanExporter(int expectedSpanCount) {
            exported = new CountDownLatch(expectedSpanCount);
        }

        @Override
        public CompletableResultCode export(Collection<SpanData> exported) {
            spans.addAll(exported);
            exported.forEach(ignored -> this.exported.countDown());
            return CompletableResultCode.ofSuccess();
        }

        private boolean await(long timeoutSeconds) {
            try {
                return exported.await(timeoutSeconds, TimeUnit.SECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return false;
            }
        }

        @Override
        public CompletableResultCode flush() {
            return CompletableResultCode.ofSuccess();
        }

        @Override
        public CompletableResultCode shutdown() {
            return CompletableResultCode.ofSuccess();
        }

        private List<SpanData> spans() {
            return List.copyOf(spans);
        }
    }

    private static final class FailingSpanExporter implements SpanExporter {
        @Override
        public CompletableResultCode export(Collection<SpanData> exported) {
            return CompletableResultCode.ofFailure();
        }

        @Override
        public CompletableResultCode flush() {
            return CompletableResultCode.ofSuccess();
        }

        @Override
        public CompletableResultCode shutdown() {
            return CompletableResultCode.ofSuccess();
        }
    }
}
