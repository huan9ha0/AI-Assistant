package com.inventory.ai.diagnostics;

import org.aspectj.lang.ProceedingJoinPoint;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/** 模型诊断切面只覆盖采集边界，不发起真实模型调用。 */
class AiModelDiagnosticAspectTest {

    private final AiModelDiagnosticAspect aspect = new AiModelDiagnosticAspect();

    @Test
    void disabledDoesNotReadArgumentsAndDirectlyProceeds() throws Throwable {
        ProceedingJoinPoint joinPoint = mock(ProceedingJoinPoint.class);
        ChatResponse response = response("ignored");
        when(joinPoint.proceed()).thenReturn(response);

        assertThat(aspect.captureCall(joinPoint)).isSameAs(response);

        verify(joinPoint).proceed();
        verifyNoMoreInteractions(joinPoint);
    }

    @Test
    void capturesSynchronousSuccessAndVisibleOutput() throws Throwable {
        ProceedingJoinPoint joinPoint = joinPoint();
        when(joinPoint.proceed()).thenReturn(response("公开回答"));

        try (AiDiagnosticTrace.Session session = AiDiagnosticTrace.open("sync")) {
            aspect.captureCall(joinPoint);

            List<AiDiagnosticTrace.Event> events = session.snapshot().events();
            assertThat(events).extracting(AiDiagnosticTrace.Event::type)
                    .containsExactly("model.request", "model.response");
            assertThat(events.get(0).fields()).containsEntry("streaming", false).containsKey("callId");
            assertThat(events.get(1).fields()).containsEntry("status", "success").containsEntry("output", "公开回答");
        }
    }

    @Test
    void capturesSynchronousFailureAndRethrowsOriginalException() throws Throwable {
        ProceedingJoinPoint joinPoint = joinPoint();
        IllegalStateException failure = new IllegalStateException("provider failed");
        when(joinPoint.proceed()).thenThrow(failure);

        try (AiDiagnosticTrace.Session session = AiDiagnosticTrace.open("sync-failure")) {
            assertThatThrownBy(() -> aspect.captureCall(joinPoint)).isSameAs(failure);

            Map<String, Object> fields = session.snapshot().events().get(1).fields();
            assertThat(fields).containsEntry("status", "failure").containsEntry("errorType", "IllegalStateException");
        }
    }

    @Test
    void capturesStreamingSuccessBeforeBlockLastReturnsWithoutAdditionalModelCall() throws Throwable {
        ProceedingJoinPoint joinPoint = joinPoint();
        when(joinPoint.proceed()).thenReturn(Flux.just(response("第一段"), response("第二段")));

        try (AiDiagnosticTrace.Session session = AiDiagnosticTrace.open("stream")) {
            ChatResponse last = ((Flux<ChatResponse>) aspect.captureStream(joinPoint)).blockLast();

            Map<String, Object> fields = session.snapshot().events().get(1).fields();
            assertThat(last).isNotNull();
            assertThat(fields).containsEntry("status", "success").containsEntry("output", "第一段第二段")
                    .containsEntry("originalOutputCharacters", 6L).containsEntry("truncated", false);
            verify(joinPoint).proceed();
        }
    }

    @Test
    void recordsPartialOutputWhenStreamingFails() throws Throwable {
        ProceedingJoinPoint joinPoint = joinPoint();
        IllegalArgumentException failure = new IllegalArgumentException("stream failed");
        when(joinPoint.proceed()).thenReturn(Flux.concat(Flux.just(response("已输出")), Flux.error(failure)));

        try (AiDiagnosticTrace.Session session = AiDiagnosticTrace.open("stream-failure")) {
            StepVerifier.create((Flux<ChatResponse>) aspect.captureStream(joinPoint)).expectNextCount(1)
                    .expectErrorMatches(error -> error == failure).verify();

            Map<String, Object> fields = session.snapshot().events().get(1).fields();
            assertThat(fields).containsEntry("status", "failure").containsEntry("output", "已输出")
                    .containsEntry("errorType", "IllegalArgumentException");
        }
    }

    @Test
    void recordsCancelledWhenStreamingSubscriptionIsCancelled() throws Throwable {
        ProceedingJoinPoint joinPoint = joinPoint();
        when(joinPoint.proceed()).thenReturn(Flux.never());

        try (AiDiagnosticTrace.Session session = AiDiagnosticTrace.open("stream-cancel")) {
            StepVerifier.create((Flux<ChatResponse>) aspect.captureStream(joinPoint)).thenCancel().verify();

            assertThat(session.snapshot().events().get(1).fields()).containsEntry("status", "cancelled");
        }
    }

    @Test
    void capsStreamingVisibleOutputAndRecordsOriginalLength() throws Throwable {
        ProceedingJoinPoint joinPoint = joinPoint();
        String output = "x".repeat(40_001);
        when(joinPoint.proceed()).thenReturn(Flux.just(response(output)));

        try (AiDiagnosticTrace.Session session = AiDiagnosticTrace.open("stream-cap")) {
            StepVerifier.create((Flux<ChatResponse>) aspect.captureStream(joinPoint)).expectNextCount(1).verifyComplete();

            Map<String, Object> fields = session.snapshot().events().get(1).fields();
            assertThat((String) fields.get("output")).hasSize(40_000);
            assertThat(fields).containsEntry("originalOutputCharacters", 40_001L).containsEntry("truncated", true);
        }
    }

    private ProceedingJoinPoint joinPoint() {
        ProceedingJoinPoint joinPoint = mock(ProceedingJoinPoint.class);
        when(joinPoint.getArgs()).thenReturn(new Object[]{new Prompt("用户问题")});
        when(joinPoint.getTarget()).thenReturn(mock(ChatModel.class));
        return joinPoint;
    }

    private ChatResponse response(String text) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
    }
}
