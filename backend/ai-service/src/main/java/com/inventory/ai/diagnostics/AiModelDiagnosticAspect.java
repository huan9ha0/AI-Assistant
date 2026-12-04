package com.inventory.ai.diagnostics;

import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.SignalType;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 在实际模型边界采集诊断数据；未显式开启诊断时不增加消息遍历或输出复制。
 */
@Aspect
@Component
public class AiModelDiagnosticAspect {

    private static final int MAX_VISIBLE_OUTPUT_CHARACTERS = 40_000;

    /** 捕获同步模型调用，并保持原返回值和异常语义。 */
    @Around("execution(* org.springframework.ai.chat.model.ChatModel+.call(org.springframework.ai.chat.prompt.Prompt))")
    Object captureCall(ProceedingJoinPoint joinPoint) throws Throwable {
        AiDiagnosticTrace.Session session = AiDiagnosticTrace.current();
        if (session == null) {
            return joinPoint.proceed();
        }
        Prompt prompt = prompt(joinPoint);
        String callId = UUID.randomUUID().toString();
        long startedAt = System.nanoTime();
        recordRequest(session, callId, prompt, joinPoint.getTarget(), false);
        try {
            ChatResponse response = (ChatResponse) joinPoint.proceed();
            recordResponse(session, callId, response, visibleText(response), startedAt, "success", null, 0, false);
            return response;
        } catch (Throwable error) {
            recordResponse(session, callId, null, "", startedAt, "failure", error, 0, false);
            throw error;
        }
    }

    /** 捕获流式模型调用，不额外订阅或再次调用模型。 */
    @Around("execution(* org.springframework.ai.chat.model.ChatModel+.stream(org.springframework.ai.chat.prompt.Prompt))")
    @SuppressWarnings("unchecked")
    Object captureStream(ProceedingJoinPoint joinPoint) throws Throwable {
        AiDiagnosticTrace.Session session = AiDiagnosticTrace.current();
        if (session == null) {
            return joinPoint.proceed();
        }
        Prompt prompt = prompt(joinPoint);
        String callId = UUID.randomUUID().toString();
        long startedAt = System.nanoTime();
        recordRequest(session, callId, prompt, joinPoint.getTarget(), true);
        Flux<ChatResponse> source;
        try {
            source = (Flux<ChatResponse>) joinPoint.proceed();
        } catch (Throwable error) {
            recordResponse(session, callId, null, "", startedAt, "failure", error, 0, false);
            throw error;
        }

        StreamCapture capture = new StreamCapture(session, callId, startedAt);
        return source.doOnNext(capture::append)
                .doOnComplete(capture::complete)
                .doOnError(capture::failure)
                .doFinally(capture::cancel);
    }

    /** 仅保存公开消息和非敏感模型参数，不读取连接配置或隐藏推理。 */
    private void recordRequest(AiDiagnosticTrace.Session session, String callId, Prompt prompt, Object target, boolean streaming) {
        try {
            Map<String, Object> fields = new LinkedHashMap<>();
            fields.put("callId", callId);
            fields.put("streaming", streaming);
            fields.put("messages", prompt.getInstructions().stream().map(message -> Map.of(
                    "role", message.getMessageType().name(),
                    "text", message.getText() == null ? "" : message.getText()
            )).toList());
            ChatOptions options = prompt.getOptions() == null && target instanceof ChatModel chatModel
                    ? chatModel.getDefaultOptions() : prompt.getOptions();
            fields.put("model", options == null ? null : options.getModel());
            fields.put("temperature", options == null ? null : options.getTemperature());
            fields.put("maxTokens", options == null ? null : options.getMaxTokens());
            session.record("model.request", fields);
        } catch (RuntimeException ignored) {
            // 诊断采集异常不能影响业务。
        }
    }

    /** 保存一次模型结果；流式取消、完成和失败均由受保护的终止入口调用。 */
    private void recordResponse(AiDiagnosticTrace.Session session, String callId, ChatResponse response,
                                String output, long startedAt, String status, Throwable error,
                                long originalOutputCharacters, boolean truncated) {
        try {
            Map<String, Object> fields = new LinkedHashMap<>();
            fields.put("callId", callId);
            fields.put("output", output);
            fields.put("elapsedMillis", (System.nanoTime() - startedAt) / 1_000_000);
            fields.put("status", status);
            if (originalOutputCharacters > 0 || truncated) {
                fields.put("originalOutputCharacters", originalOutputCharacters);
                fields.put("truncated", truncated);
            }
            if (error != null) {
                fields.put("errorType", error.getClass().getSimpleName());
                fields.put("error", String.valueOf(error.getMessage()));
            }
            Object responseModel = null;
            Object inputTokens = null;
            Object outputTokens = null;
            if (response != null && response.getMetadata() != null) {
                responseModel = response.getMetadata().getModel();
                if (response.getMetadata().getUsage() != null) {
                    inputTokens = response.getMetadata().getUsage().getPromptTokens();
                    outputTokens = response.getMetadata().getUsage().getCompletionTokens();
                }
            }
            fields.put("responseModel", responseModel);
            fields.put("inputTokens", inputTokens);
            fields.put("outputTokens", outputTokens);
            session.record("model.response", fields);
        } catch (RuntimeException ignored) {
            // 诊断采集异常不能影响业务。
        }
    }

    /** 从切点参数读取提示词；切点已约束参数类型，异常时返回空提示词避免改变业务。 */
    private Prompt prompt(ProceedingJoinPoint joinPoint) {
        Object[] arguments = joinPoint.getArgs();
        return arguments.length == 0 || !(arguments[0] instanceof Prompt prompt) ? new Prompt("") : prompt;
    }

    /** 只读取公开回答文本，不访问供应商隐藏推理字段。 */
    private String visibleText(ChatResponse response) {
        if (response == null || response.getResult() == null || response.getResult().getOutput() == null) {
            return "";
        }
        String text = response.getResult().getOutput().getText();
        return text == null ? "" : text;
    }

    /** 流式回调持有会话引用，避免依赖 Reactor 线程中的 ThreadLocal。 */
    private final class StreamCapture {
        private final AiDiagnosticTrace.Session session;
        private final String callId;
        private final long startedAt;
        private final StringBuilder visible = new StringBuilder();
        private final AtomicLong originalOutputCharacters = new AtomicLong();
        private ChatResponse lastResponse;
        private final AtomicBoolean recorded = new AtomicBoolean();

        private StreamCapture(AiDiagnosticTrace.Session session, String callId, long startedAt) {
            this.session = session;
            this.callId = callId;
            this.startedAt = startedAt;
        }

        private void append(ChatResponse response) {
            try {
                String text = visibleText(response);
                originalOutputCharacters.addAndGet(text.length());
                int remaining = MAX_VISIBLE_OUTPUT_CHARACTERS - visible.length();
                if (remaining > 0) {
                    visible.append(text, 0, Math.min(remaining, text.length()));
                }
                lastResponse = response;
            } catch (RuntimeException ignored) {
                // 输出采集失败不能使原始流失败。
            }
        }

        private void complete() {
            recordTerminal("success", null);
        }

        private void failure(Throwable error) {
            recordTerminal("failure", error);
        }

        private void cancel(SignalType signalType) {
            if (signalType == SignalType.CANCEL) {
                recordTerminal("cancelled", null);
            }
        }

        private void recordTerminal(String status, Throwable error) {
            if (!recorded.compareAndSet(false, true)) {
                return;
            }
            long originalCharacters = originalOutputCharacters.get();
            recordResponse(session, callId, lastResponse, visible.toString(), startedAt, status, error,
                    originalCharacters, originalCharacters > MAX_VISIBLE_OUTPUT_CHARACTERS);
        }
    }
}
