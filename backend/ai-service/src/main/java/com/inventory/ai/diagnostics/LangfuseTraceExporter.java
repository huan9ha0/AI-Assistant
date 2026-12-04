package com.inventory.ai.diagnostics;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.context.Context;
import io.opentelemetry.exporter.otlp.http.trace.OtlpHttpSpanExporter;
import io.opentelemetry.sdk.OpenTelemetrySdk;
import io.opentelemetry.sdk.resources.Resource;
import io.opentelemetry.sdk.trace.IdGenerator;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.export.BatchSpanProcessor;
import io.opentelemetry.sdk.trace.export.SpanExporter;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * 将已脱敏的 AI 诊断快照异步导出到 Langfuse，不接入全局 OpenTelemetry Provider。
 */
@Slf4j
@Component
public class LangfuseTraceExporter {

    private static final String TRACE_NAME = "AI对话";
    private static final String OBSERVATION_TYPE = "langfuse.observation.type";
    private static final String OBSERVATION_INPUT = "langfuse.observation.input";
    private static final String OBSERVATION_OUTPUT = "langfuse.observation.output";
    private static final String OBSERVATION_LEVEL = "langfuse.observation.level";
    private static final String OBSERVATION_STATUS_MESSAGE = "langfuse.observation.status_message";
    private static final String TRACE_NAME_ATTRIBUTE = "langfuse.trace.name";
    private static final String SESSION_ID_ATTRIBUTE = "langfuse.session.id";
    private static final ObjectMapper JSON = new ObjectMapper();

    private final LangfuseProperties properties;
    private final ThreadPoolExecutor exportExecutor;
    private final SdkTracerProvider tracerProvider;
    private final SpanExporter spanExporter;
    private final Tracer tracer;

    /**
     * 使用真实 OTLP HTTP Exporter 初始化独立 SDK；未配置时完全不创建网络 Exporter。
     */
    @Autowired
    public LangfuseTraceExporter(LangfuseProperties properties) {
        this(properties, null);
    }

    /**
     * 供同包测试注入内存 Exporter，生产代码只使用默认构造器。
     */
    LangfuseTraceExporter(LangfuseProperties properties, SpanExporter testSpanExporter) {
        this.properties = properties;
        this.exportExecutor = new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(8), daemonThreadFactory(), new ThreadPoolExecutor.AbortPolicy());
        if (!isConfigured()) {
            tracerProvider = null;
            spanExporter = null;
            tracer = null;
            return;
        }
        spanExporter = testSpanExporter == null ? createOtlpExporter() : testSpanExporter;
        tracerProvider = SdkTracerProvider.builder()
                .setResource(Resource.getDefault().merge(Resource.create(Attributes.of(
                        AttributeKey.stringKey("service.name"), "inventory-ai"))))
                .setIdGenerator(new FixedTraceIdGenerator())
                .addSpanProcessor(BatchSpanProcessor.builder(spanExporter)
                        .setMaxQueueSize(256)
                        .setMaxExportBatchSize(64)
                        .setScheduleDelay(200, TimeUnit.MILLISECONDS)
                        .build())
                .build();
        tracer = OpenTelemetrySdk.builder().setTracerProvider(tracerProvider).build().getTracer("inventory-ai-langfuse");
    }

    /**
     * 是否已具备导出所需的开关、地址和密钥。
     */
    public boolean isConfigured() {
        return properties != null && properties.isEnabled()
                && hasText(properties.getBaseUrl())
                && hasText(properties.getPublicKey())
                && hasText(properties.getSecretKey());
    }

    /**
     * 生成 Langfuse 控制台中的追踪详情地址；无项目或非法 ID 时返回空字符串。
     */
    public String traceUrl(String diagnosticTraceId) {
        String traceId = normalizedTraceId(diagnosticTraceId);
        if (!hasText(properties == null ? null : properties.getBaseUrl())
                || !hasText(properties.getProjectId()) || traceId == null) {
            return "";
        }
        return trimTrailingSlash(properties.getBaseUrl()) + "/project/" + properties.getProjectId() + "/traces/" + traceId;
    }

    /**
     * 将快照投入有界后台队列；排队或导出失败均不得影响主 AI 请求。
     */
    public void export(AiDiagnosticTrace.Trace trace) {
        if (!isConfigured() || trace == null || tracer == null || normalizedTraceId(trace.traceId()) == null) {
            return;
        }
        try {
            exportExecutor.execute(() -> exportSnapshot(trace));
        } catch (RuntimeException ignored) {
            log.warn("Langfuse 追踪导出队列已满，已跳过本次诊断追踪");
        }
    }

    /**
     * 关闭后台线程和独立 SDK，不触碰应用全局的 OTel 生命周期。
     */
    @PreDestroy
    public void close() {
        exportExecutor.shutdown();
        try {
            if (!exportExecutor.awaitTermination(3, TimeUnit.SECONDS)) {
                exportExecutor.shutdownNow();
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            exportExecutor.shutdownNow();
        }
        if (tracerProvider != null) {
            tracerProvider.close();
        }
    }

    private SpanExporter createOtlpExporter() {
        String authorization = Base64.getEncoder().encodeToString((properties.getPublicKey() + ":" + properties.getSecretKey())
                .getBytes(StandardCharsets.UTF_8));
        return OtlpHttpSpanExporter.builder()
                .setEndpoint(trimTrailingSlash(properties.getBaseUrl()) + "/api/public/otel/v1/traces")
                .addHeader("Authorization", "Basic " + authorization)
                .addHeader("x-langfuse-ingestion-version", "4")
                .setTimeout(3, TimeUnit.SECONDS)
                .build();
    }

    private void exportSnapshot(AiDiagnosticTrace.Trace trace) {
        try {
            List<AiDiagnosticTrace.Event> events = trace.events().stream()
                    .sorted(Comparator.comparing(AiDiagnosticTrace.Event::sequence)).toList();
            Instant startedAt = events.isEmpty() ? Instant.now() : events.get(0).timestamp();
            Instant endedAt = events.isEmpty() ? startedAt : events.get(events.size() - 1).timestamp();
            TraceContext traceContext = traceContext(events);
            FixedTraceIdGenerator.force(normalizedTraceId(trace.traceId()));
            Span root = startRootSpan(startedAt, trace, traceContext);
            FixedTraceIdGenerator.clear();
            Map<String, ActiveSpan> activeSpans = new LinkedHashMap<>();
            Map<String, ActiveSpan> generations = new LinkedHashMap<>();
            Context rootContext = Context.root().with(root);
            for (AiDiagnosticTrace.Event event : events) {
                processEvent(event, rootContext, activeSpans, generations, traceContext);
            }
            for (ActiveSpan unfinished : activeSpans.values()) {
                finish(unfinished, endedAt, true, "诊断区间缺少结束事件");
            }
            for (ActiveSpan unfinished : generations.values()) {
                finish(unfinished, endedAt, true, "模型调用缺少响应事件");
            }
            root.setAttribute(OBSERVATION_OUTPUT, json(rootOutput(events)));
            if (hasRootFailure(events)) {
                root.setStatus(StatusCode.ERROR, "AI 对话失败");
                root.setAttribute(OBSERVATION_LEVEL, "ERROR");
            }
            if (trace.droppedEvents() > 0) {
                root.setAttribute("langfuse.observation.metadata.dropped_events", trace.droppedEvents());
                root.setStatus(StatusCode.ERROR, "诊断事件超过采集上限");
            }
            root.end(endedAt.toEpochMilli(), TimeUnit.MILLISECONDS);
        } catch (RuntimeException ignored) {
            // 导出异常不能影响后台线程和业务请求，也不输出可能包含鉴权信息的异常文本。
            log.warn("Langfuse 诊断追踪导出失败，已忽略本次快照");
        } finally {
            FixedTraceIdGenerator.clear();
        }
    }

    private Span startRootSpan(Instant startedAt, AiDiagnosticTrace.Trace trace, TraceContext traceContext) {
        Span root = tracer.spanBuilder(TRACE_NAME).setNoParent().setSpanKind(SpanKind.INTERNAL)
                .setStartTimestamp(startedAt.toEpochMilli(), TimeUnit.MILLISECONDS).startSpan();
        applyTraceAttributes(root, traceContext);
        root.setAttribute(OBSERVATION_TYPE, "span");
        root.setAttribute(OBSERVATION_INPUT, json(rootInput(trace)));
        root.setAttribute("langfuse.trace.metadata.diagnostic_trace_id", trace.traceId());
        root.setAttribute("langfuse.trace.metadata.diagnostic_label", trace.label());
        return root;
    }

    private void processEvent(AiDiagnosticTrace.Event event, Context rootContext, Map<String, ActiveSpan> activeSpans,
                              Map<String, ActiveSpan> generations, TraceContext traceContext) {
        if ("model.request".equals(event.type())) {
            String callId = value(event.fields().get("callId"));
            ActiveSpan generation = startChild("模型调用", parentContext(event, rootContext, activeSpans), event.timestamp(), traceContext);
            generation.span.setAttribute(OBSERVATION_TYPE, "generation");
            generation.span.setAttribute(OBSERVATION_INPUT, json(event.fields().getOrDefault("messages", event.fields())));
            generation.span.setAttribute(OBSERVATION_OUTPUT, json(Map.of()));
            setString(generation.span, "langfuse.observation.model.name", event.fields().get("model"));
            generation.span.setAttribute("langfuse.observation.model.parameters", json(modelParameters(event.fields())));
            applyMetadata(generation.span, mergedMetadata(event, activeSpans));
            if (hasText(callId)) {
                generations.put(callId, generation);
            }
            return;
        }
        if ("model.response".equals(event.type())) {
            String callId = value(event.fields().get("callId"));
            ActiveSpan generation = generations.remove(callId);
            if (generation == null) {
                generation = startChild("模型调用", parentContext(event, rootContext, activeSpans), event.timestamp(), traceContext);
                generation.span.setAttribute(OBSERVATION_TYPE, "generation");
                generation.span.setAttribute(OBSERVATION_INPUT, json(Map.of()));
            }
            generation.span.setAttribute(OBSERVATION_OUTPUT, json(event.fields().getOrDefault("output", "")));
            setString(generation.span, "langfuse.observation.model.name", event.fields().get("responseModel"));
            generation.span.setAttribute("langfuse.observation.usage_details", json(tokenUsage(event.fields())));
            setTokenAttributes(generation.span, event.fields());
            applyMetadata(generation.span, mergedMetadata(event, activeSpans));
            finish(generation, event.timestamp(), failed(event), failureMessage(event.fields()));
            return;
        }
        if (event.type().endsWith(".start") && hasText(event.spanId())) {
            ActiveSpan child = startChild(event.type().substring(0, event.type().length() - 6),
                    parentContext(event, rootContext, activeSpans), event.timestamp(), traceContext);
            child.span.setAttribute(OBSERVATION_TYPE, "span");
            child.span.setAttribute(OBSERVATION_INPUT, json(event.fields()));
            applyMetadata(child.span, event.fields());
            activeSpans.put(event.spanId(), new ActiveSpan(child.span, child.context, Map.copyOf(event.fields())));
            return;
        }
        if (event.type().endsWith(".end") && hasText(event.spanId())) {
            ActiveSpan child = activeSpans.remove(event.spanId());
            if (child == null) {
                child = startChild(event.type().substring(0, event.type().length() - 4),
                        parentContext(event, rootContext, activeSpans), event.timestamp(), traceContext);
                child.span.setAttribute(OBSERVATION_TYPE, "span");
            }
            child.span.setAttribute(OBSERVATION_OUTPUT, json(event.fields()));
            applyMetadata(child.span, event.fields());
            finish(child, event.timestamp(), failed(event), failureMessage(event.fields()));
            return;
        }
        ActiveSpan observation = startChild(event.type(), parentContext(event, rootContext, activeSpans), event.timestamp(), traceContext);
        observation.span.setAttribute(OBSERVATION_TYPE, "event");
        observation.span.setAttribute(OBSERVATION_INPUT, json(event.fields()));
        Object output = eventOutput(event.fields());
        observation.span.setAttribute(OBSERVATION_OUTPUT, json(output == null ? Map.of() : output));
        if (failed(event)) {
            observation.span.setStatus(StatusCode.ERROR, failureMessage(event.fields()));
            observation.span.setAttribute(OBSERVATION_LEVEL, "ERROR");
        }
        observation.span.end(event.timestamp().toEpochMilli(), TimeUnit.MILLISECONDS);
    }

    private ActiveSpan startChild(String name, Context parent, Instant startedAt, TraceContext traceContext) {
        Span span = tracer.spanBuilder(name).setParent(parent).setSpanKind(SpanKind.INTERNAL)
                .setStartTimestamp(startedAt.toEpochMilli(), TimeUnit.MILLISECONDS).startSpan();
        applyTraceAttributes(span, traceContext);
        return new ActiveSpan(span, parent, Map.of());
    }

    private Context parentContext(AiDiagnosticTrace.Event event, Context rootContext, Map<String, ActiveSpan> activeSpans) {
        ActiveSpan parent = event.type().endsWith(".start") ? activeSpans.get(event.parentSpanId())
                : activeSpans.get(event.spanId());
        if (parent == null) {
            parent = event.type().endsWith(".start") ? activeSpans.get(event.spanId())
                    : activeSpans.get(event.parentSpanId());
        }
        return parent == null ? rootContext : parent.context.with(parent.span);
    }

    private void applyTraceAttributes(Span span, TraceContext context) {
        span.setAttribute(TRACE_NAME_ATTRIBUTE, TRACE_NAME);
        if (hasText(context.sessionId)) {
            span.setAttribute(SESSION_ID_ATTRIBUTE, context.sessionId);
        }
        if (hasText(context.conversationId)) {
            span.setAttribute("langfuse.trace.metadata.conversation_id", context.conversationId);
        }
    }

    private void finish(ActiveSpan activeSpan, Instant endedAt, boolean failure, String message) {
        if (failure) {
            activeSpan.span.setStatus(StatusCode.ERROR, message == null ? "诊断失败" : message);
            activeSpan.span.setAttribute(OBSERVATION_LEVEL, "ERROR");
            setString(activeSpan.span, OBSERVATION_STATUS_MESSAGE, message);
        }
        activeSpan.span.end(endedAt.toEpochMilli(), TimeUnit.MILLISECONDS);
    }

    private TraceContext traceContext(List<AiDiagnosticTrace.Event> events) {
        String sessionId = null;
        String conversationId = null;
        for (AiDiagnosticTrace.Event event : events) {
            if (sessionId == null) {
                sessionId = value(event.fields().get("sessionId"));
            }
            if (conversationId == null) {
                conversationId = value(event.fields().get("conversationId"));
            }
        }
        return new TraceContext(sessionId == null ? conversationId : sessionId, conversationId);
    }

    private Map<String, Object> rootInput(AiDiagnosticTrace.Trace trace) {
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("diagnosticLabel", trace.label());
        trace.events().stream().filter(event -> event.type().endsWith(".request") || event.type().endsWith(".started"))
                .findFirst().ifPresent(event -> input.put("request", event.fields()));
        return input;
    }

    private Object rootOutput(List<AiDiagnosticTrace.Event> events) {
        Map<String, Object> output = new LinkedHashMap<>();
        events.stream().filter(event -> "diagnostic.answer".equals(event.type()) || "chat.answer".equals(event.type())
                        || "chat.result".equals(event.type()))
                .reduce((first, second) -> second).ifPresent(event -> output.put("answer", event.fields().getOrDefault("answer",
                        event.fields().getOrDefault("output", event.fields()))));
        events.stream().filter(this::failed).reduce((first, second) -> second).ifPresent(event -> output.put("failure", Map.of(
                "type", event.type(), "message", failureMessage(event.fields()) == null ? "AI 对话失败" : failureMessage(event.fields()))));
        return output;
    }

    private Map<String, Object> modelParameters(Map<String, Object> fields) {
        Map<String, Object> parameters = new LinkedHashMap<>();
        copyIfPresent(fields, parameters, "temperature");
        copyIfPresent(fields, parameters, "maxTokens");
        copyIfPresent(fields, parameters, "streaming");
        return parameters;
    }

    private Object eventOutput(Map<String, Object> fields) {
        for (String key : List.of("output", "result", "answer", "evidence", "documents")) {
            if (fields.containsKey(key)) {
                return fields.get(key);
            }
        }
        return null;
    }

    private Map<String, Object> tokenUsage(Map<String, Object> fields) {
        Map<String, Object> usage = new LinkedHashMap<>();
        if (fields.get("inputTokens") != null) {
            usage.put("input", fields.get("inputTokens"));
        }
        if (fields.get("outputTokens") != null) {
            usage.put("output", fields.get("outputTokens"));
        }
        return usage;
    }

    private void setTokenAttributes(Span span, Map<String, Object> fields) {
        setLong(span, "gen_ai.usage.input_tokens", fields.get("inputTokens"));
        setLong(span, "gen_ai.usage.output_tokens", fields.get("outputTokens"));
    }

    private void setLong(Span span, String key, Object value) {
        if (value instanceof Number number) {
            span.setAttribute(key, number.longValue());
        }
    }

    private Map<String, Object> mergedMetadata(AiDiagnosticTrace.Event event, Map<String, ActiveSpan> activeSpans) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        ActiveSpan parent = activeSpans.get(event.spanId());
        if (parent == null) {
            parent = activeSpans.get(event.parentSpanId());
        }
        if (parent != null) {
            metadata.putAll(parent.metadata());
        }
        metadata.putAll(event.fields());
        return metadata;
    }

    private void applyMetadata(Span span, Map<String, Object> fields) {
        for (String key : List.of("callId", "runId", "step", "attempt", "elapsedMillis")) {
            if (fields.containsKey(key) && fields.get(key) != null) {
                setString(span, "langfuse.observation.metadata." + camelToSnake(key), fields.get(key));
            }
        }
    }

    private String camelToSnake(String value) {
        return value.replaceAll("([a-z])([A-Z])", "$1_$2").toLowerCase(Locale.ROOT);
    }

    private void copyIfPresent(Map<String, Object> source, Map<String, Object> target, String key) {
        if (source.containsKey(key) && source.get(key) != null) {
            target.put(key, source.get(key));
        }
    }

    private boolean failed(AiDiagnosticTrace.Event event) {
        return event.type().endsWith(".failure") || failed(event.fields());
    }

    private boolean failed(Map<String, Object> fields) {
        String status = value(fields.get("status"));
        return "failure".equalsIgnoreCase(status) || "failed".equalsIgnoreCase(status)
                || "cancelled".equalsIgnoreCase(status) || Boolean.FALSE.equals(fields.get("success"))
                || hasText(value(fields.get("error")));
    }

    private String failureMessage(Map<String, Object> fields) {
        String message = value(fields.get("error"));
        return hasText(message) ? message : value(fields.get("message"));
    }

    private boolean hasRootFailure(List<AiDiagnosticTrace.Event> events) {
        return events.stream().anyMatch(this::failed);
    }

    private String json(Object value) {
        try {
            return JSON.writeValueAsString(value == null ? Map.of() : value);
        } catch (JsonProcessingException ignored) {
            return "{\"diagnosticCapture\":\"序列化失败\"}";
        }
    }

    private void setString(Span span, String key, Object value) {
        String text = value(value);
        if (hasText(text)) {
            span.setAttribute(key, text);
        }
    }

    private static String value(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private static String normalizedTraceId(String traceId) {
        if (traceId == null) {
            return null;
        }
        String normalized = traceId.replace("-", "").toLowerCase(Locale.ROOT);
        return normalized.matches("[0-9a-f]{32}") ? normalized : null;
    }

    private static String trimTrailingSlash(String value) {
        return value == null ? "" : value.replaceFirst("/+$", "");
    }

    private static ThreadFactory daemonThreadFactory() {
        return runnable -> {
            Thread thread = new Thread(runnable, "langfuse-trace-exporter");
            thread.setDaemon(true);
            return thread;
        };
    }

    private record ActiveSpan(Span span, Context context, Map<String, Object> metadata) {
    }

    private record TraceContext(String sessionId, String conversationId) {
    }

    private static final class FixedTraceIdGenerator implements IdGenerator {
        private static final ThreadLocal<String> TRACE_ID = new ThreadLocal<>();
        private final IdGenerator delegate = IdGenerator.random();

        private static void force(String traceId) {
            TRACE_ID.set(traceId);
        }

        private static void clear() {
            TRACE_ID.remove();
        }

        @Override
        public String generateTraceId() {
            String traceId = TRACE_ID.get();
            return traceId == null ? delegate.generateTraceId() : traceId;
        }

        @Override
        public String generateSpanId() {
            return delegate.generateSpanId();
        }
    }
}
