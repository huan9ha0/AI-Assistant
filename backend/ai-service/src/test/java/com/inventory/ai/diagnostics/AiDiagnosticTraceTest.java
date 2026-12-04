package com.inventory.ai.diagnostics;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

class AiDiagnosticTraceTest {

    @Test
    void shouldDoNothingWithoutExplicitSessionAndKeepThreadsIsolated() throws Exception {
        AiDiagnosticTrace.event("outside", Map.of("value", "ignored"));
        assertThat(AiDiagnosticTrace.current()).isNull();

        try (AiDiagnosticTrace.Session session = AiDiagnosticTrace.open("case-1")) {
            ExecutorService executor = Executors.newSingleThreadExecutor();
            try {
                Future<AiDiagnosticTrace.Session> current = executor.submit(AiDiagnosticTrace::current);
                assertThat(current.get()).isNull();
                Future<Void> asyncRecord = executor.submit(new Callable<>() {
                    @Override
                    public Void call() {
                        session.record("reactor.complete", Map.of("result", "ok"));
                        return null;
                    }
                });
                asyncRecord.get();
            } finally {
                executor.shutdownNow();
            }

            assertThat(session.snapshot().events()).singleElement()
                    .extracting(AiDiagnosticTrace.Event::type).isEqualTo("reactor.complete");
            assertThat(session.snapshot().events().get(0).spanId()).isNull();
        }
        assertThat(AiDiagnosticTrace.current()).isNull();
    }

    @Test
    void shouldRestoreParentAfterNestedSessionClosed() {
        try (AiDiagnosticTrace.Session parent = AiDiagnosticTrace.open("parent")) {
            parent.record("parent.before", Map.of());
            try (AiDiagnosticTrace.Session child = AiDiagnosticTrace.open("child")) {
                assertThat(AiDiagnosticTrace.current()).isSameAs(child);
                child.record("child.event", Map.of());
            }
            assertThat(AiDiagnosticTrace.current()).isSameAs(parent);
            parent.record("parent.after", Map.of());

            assertThat(parent.snapshot().events()).extracting(AiDiagnosticTrace.Event::type)
                    .containsExactly("parent.before", "parent.after");
        }
    }

    @Test
    void shouldRedactSensitiveValuesAndBoundTextAndEvents() {
        try (AiDiagnosticTrace.Session session = AiDiagnosticTrace.open("case")) {
            String tooLong = "x".repeat(40_001);
            session.record("payload", Map.of(
                    "token", "secret-token",
                    "message", "Bearer abc123 password=pass-123 api_key=key-456 token=token-789 手机13912345678 邮箱foo@example.com 身份证11010519491231002X",
                    "nested", Map.of("password", "hidden"),
                    "large", tooLong,
                    "opaque", new Object(),
                    "inputTokens", 12,
                    "output_tokens", 34,
                    "max-tokens", 56
            ));
            Map<String, Object> nullableFields = new java.util.LinkedHashMap<>();
            nullableFields.put("nullable", null);
            nullableFields.put("normal", "正常文本");
            session.record("nullable", nullableFields);
            for (int index = 0; index < 500; index++) {
                session.record("limited", Map.of("index", index));
            }

            AiDiagnosticTrace.Trace trace = session.snapshot();
            Map<String, Object> fields = trace.events().get(0).fields();
            assertThat(trace.events()).hasSize(500);
            assertThat(trace.droppedEvents()).isEqualTo(2);
            assertThat(fields.get("token")).isEqualTo("[已脱敏]");
            assertThat(fields.get("message").toString()).doesNotContain(
                    "abc123", "pass-123", "key-456", "token-789", "13912345678", "foo@example.com", "11010519491231002X"
            );
            assertThat(fields).containsEntry("inputTokens", 12).containsEntry("output_tokens", 34).containsEntry("max-tokens", 56);
            assertThat(((Map<?, ?>) fields.get("nested")).get("password")).isEqualTo("[已脱敏]");
            assertThat(fields.get("opaque")).isEqualTo("[java.lang.Object]");
            assertThat(fields.get("large")).isInstanceOf(AiDiagnosticTrace.CapturedText.class);
            AiDiagnosticTrace.CapturedText capturedText = (AiDiagnosticTrace.CapturedText) fields.get("large");
            assertThat(capturedText.value()).hasSize(40_000);
            assertThat(capturedText.originalLength()).isEqualTo(40_001);
            assertThat(capturedText.truncated()).isTrue();
            assertThat(trace.events().get(1).fields())
                    .containsEntry("nullable", "[null]")
                    .containsEntry("normal", "正常文本");
        }
    }

    @Test
    void shouldRecordSpanFailureElapsedAndOrder() {
        try (AiDiagnosticTrace.Session session = AiDiagnosticTrace.open("case")) {
            try (AiDiagnosticTrace.Span ignored = AiDiagnosticTrace.span("chat.model", Map.of("model", "test"))) {
                session.record("chat.delta", Map.of("content", "partial"));
                ignored.failure(new IllegalStateException("Bearer leaked-token"));
            }

            List<AiDiagnosticTrace.Event> events = session.snapshot().events();
            assertThat(events).extracting(AiDiagnosticTrace.Event::sequence).containsExactly(1L, 2L, 3L);
            assertThat(events).extracting(AiDiagnosticTrace.Event::type)
                    .containsExactly("chat.model.start", "chat.delta", "chat.model.end");
            assertThat(events.get(1).spanId()).isEqualTo(events.get(0).spanId());
            Map<String, Object> endFields = events.get(events.size() - 1).fields();
            assertThat(endFields).containsEntry("status", "FAILURE");
            assertThat((Long) endFields.get("elapsedMillis")).isGreaterThanOrEqualTo(0L);
            assertThat(endFields.get("message").toString()).doesNotContain("leaked-token");
        }
    }
}
