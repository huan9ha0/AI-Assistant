package com.inventory.ai.diagnostics;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;

/**
 * AI 单次诊断追踪收集器。默认不采集；只有 {@link #open(String)} 显式开启的线程会记录事件。
 * 不写日志、不落盘，调用方只能从 {@link Session#snapshot()} 取得已脱敏快照。
 */
public final class AiDiagnosticTrace {

    private static final int MAX_EVENTS = 500;
    private static final int MAX_STRING_LENGTH = 40_000;
    private static final int MAX_SANITIZE_DEPTH = 16;
    private static final Pattern SENSITIVE_KEY = Pattern.compile("(?i).*(password|token|secret|api[_-]?key|authorization|cookie).*");
    private static final Pattern BEARER = Pattern.compile("(?i)bearer\\s+[^\\s,;]+");
    private static final Pattern INLINE_CREDENTIAL = Pattern.compile(
            "(?i)\\b(password|token|secret|api[_-]?key|authorization|cookie)\\s*=\\s*[^\\s,;]+"
    );
    private static final Pattern MOBILE = Pattern.compile("(?<!\\d)1[3-9]\\d{9}(?!\\d)");
    private static final Pattern EMAIL = Pattern.compile("(?i)[a-z0-9._%+-]+@[a-z0-9.-]+\\.[a-z]{2,}");
    private static final Pattern ID_CARD = Pattern.compile("(?<![0-9Xx])\\d{17}[0-9Xx](?![0-9Xx])|(?<!\\d)\\d{15}(?!\\d)");
    private static final ThreadLocal<Scope> CURRENT_SCOPE = new ThreadLocal<>();

    private AiDiagnosticTrace() {
    }

    /**
     * 为当前线程开启一次诊断会话。嵌套会话关闭后会恢复父会话。
     *
     * @param label 本次诊断的业务标签，例如测评题号
     * @return 当前线程的诊断会话
     */
    public static Session open(String label) {
        try {
            Scope previous = CURRENT_SCOPE.get();
            Session session = new Session(label, previous);
            CURRENT_SCOPE.set(new Scope(session, previous));
            return session;
        } catch (RuntimeException ignored) {
            return Session.inactive();
        }
    }

    /**
     * 返回当前线程已显式开启的会话；未开启时返回 {@code null}。
     *
     * @return 当前诊断会话，或 {@code null}
     */
    public static Session current() {
        Scope scope = CURRENT_SCOPE.get();
        return scope == null ? null : scope.session;
    }

    /** 捕获当前诊断会话及父区间，供受控工作线程建立正确的子区间。 */
    public static TraceContext captureContext() {
        Scope scope = CURRENT_SCOPE.get();
        return scope == null ? TraceContext.inactive() : new TraceContext(scope.session, scope.activeSpan);
    }

    /** 将已捕获的诊断上下文临时绑定到当前线程，关闭后恢复原上下文。 */
    public static ScopeHandle attach(TraceContext context) {
        Scope previous = CURRENT_SCOPE.get();
        if (context == null || context.session == null || !context.session.accepting()) {
            return new ScopeHandle(previous, false);
        }
        Scope attached = new Scope(context.session, previous);
        attached.activeSpan = context.parentSpan;
        CURRENT_SCOPE.set(attached);
        return new ScopeHandle(previous, true);
    }

    /**
     * 向当前会话写事件；未开启会话时直接返回。
     *
     * @param type 事件类型
     * @param fields 事件字段
     */
    public static void event(String type, Map<String, ?> fields) {
        try {
            Session session = current();
            if (session != null) {
                session.record(type, fields);
            }
        } catch (RuntimeException ignored) {
            // 诊断采集不能影响业务。
        }
    }

    /**
     * 创建当前会话的计时区间；未开启会话时返回无操作区间。
     *
     * @param type 区间类型
     * @param fields 开始字段
     * @return 支持 try-with-resources 的区间
     */
    public static Span span(String type, Map<String, ?> fields) {
        try {
            Scope scope = CURRENT_SCOPE.get();
            if (scope == null || !scope.session.accepting()) {
                return Span.inactive();
            }
            Span span = new Span(scope.session, scope, scope.activeSpan, type, fields);
            scope.activeSpan = span;
            span.recordStart();
            return span;
        } catch (RuntimeException ignored) {
            return Span.inactive();
        }
    }

    private static Map<String, Object> sanitizeFields(Map<String, ?> fields) {
        try {
            if (fields == null || fields.isEmpty()) {
                return Map.of();
            }
            Map<String, Object> result = new LinkedHashMap<>();
            for (Map.Entry<String, ?> entry : fields.entrySet()) {
                String key = entry.getKey() == null ? "null" : entry.getKey();
                result.put(key, isSensitiveKey(key) ? "[已脱敏]" : sanitize(entry.getValue(), 0));
            }
            return Map.copyOf(result);
        } catch (RuntimeException ignored) {
            return Map.of("diagnosticCapture", "[字段采集失败]");
        }
    }

    private static Object sanitize(Object value, int depth) {
        if (value == null) {
            return "[null]";
        }
        if (depth >= MAX_SANITIZE_DEPTH) {
            return "[嵌套过深已省略]";
        }
        if (value instanceof String string) {
            return sanitizeString(string);
        }
        if (value instanceof Number || value instanceof Boolean || value instanceof Character || value instanceof Enum<?>) {
            return value;
        }
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> result = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                String key = entry.getKey() instanceof String stringKey ? stringKey
                        : entry.getKey() == null ? "null" : entry.getKey().getClass().getName();
                result.put(key, isSensitiveKey(key) ? "[已脱敏]" : sanitize(entry.getValue(), depth + 1));
            }
            return Map.copyOf(result);
        }
        if (value instanceof Collection<?> collection) {
            List<Object> result = new ArrayList<>(collection.size());
            for (Object item : collection) {
                result.add(sanitize(item, depth + 1));
            }
            return List.copyOf(result);
        }
        return "[" + value.getClass().getName() + "]";
    }

    private static Object sanitizeString(String value) {
        String result = BEARER.matcher(value).replaceAll("Bearer [已脱敏]");
        result = INLINE_CREDENTIAL.matcher(result).replaceAll("$1=[已脱敏]");
        result = MOBILE.matcher(result).replaceAll("[手机号已脱敏]");
        result = EMAIL.matcher(result).replaceAll("[邮箱已脱敏]");
        result = ID_CARD.matcher(result).replaceAll("[身份证已脱敏]");
        return result.length() <= MAX_STRING_LENGTH ? result
                : new CapturedText(result.substring(0, MAX_STRING_LENGTH), result.length(), true);
    }

    private static String safeText(String value) {
        Object sanitized = sanitizeString(value == null ? "" : value.trim());
        return sanitized instanceof CapturedText text ? text.value() : (String) sanitized;
    }

    private static boolean isSensitiveKey(String key) {
        String normalized = key.replace("_", "").replace("-", "").toLowerCase(Locale.ROOT);
        if (normalized.equals("inputtokens") || normalized.equals("outputtokens")
                || normalized.equals("maxtokens") || normalized.equals("totaltokens")) {
            return false;
        }
        return SENSITIVE_KEY.matcher(key).matches();
    }

    /**
     * 单次诊断会话。跨 Reactor 线程时应持有本对象并调用 {@link #record(String, Map)}；
     * 跨线程不自动继承 Span，避免错误把异步事件关联到别的调用区间。
     */
    public static final class Session implements AutoCloseable {
        private static final Session INACTIVE = new Session();
        private final String traceId;
        private final String label;
        private final Scope previousScope;
        private final AtomicLong sequence = new AtomicLong();
        private final AtomicLong spanSequence = new AtomicLong();
        private final AtomicLong droppedEvents = new AtomicLong();
        private final List<Event> events = new ArrayList<>();
        private final AtomicBoolean accepting = new AtomicBoolean(true);

        private Session(String label, Scope previousScope) {
            this.traceId = UUID.randomUUID().toString();
            this.label = safeText(label);
            this.previousScope = previousScope;
        }

        private Session() {
            traceId = "";
            label = "";
            previousScope = null;
            accepting.set(false);
        }

        private static Session inactive() {
            return INACTIVE;
        }

        private boolean accepting() {
            return accepting.get();
        }

        /**
         * 写入会话事件，可供异步回调直接调用。
         *
         * @param type 事件类型
         * @param fields 事件字段
         */
        public void record(String type, Map<String, ?> fields) {
            try {
                if (!accepting()) {
                    return;
                }
                Scope scope = CURRENT_SCOPE.get();
                Span span = scope != null && scope.session == this ? scope.activeSpan : null;
                append(type, fields, span == null ? null : span.spanId, span == null ? null : span.parentSpanId);
            } catch (RuntimeException ignored) {
                // 诊断采集不能影响业务。
            }
        }

        /**
         * 返回不可变且已脱敏的诊断快照。
         *
         * @return 本会话当前采集结果
         */
        public Trace snapshot() {
            synchronized (events) {
                return new Trace(traceId, label, List.copyOf(events), droppedEvents.get());
            }
        }

        /**
         * 结束会话并恢复当前线程父会话；已有快照仍可读取。
         */
        @Override
        public void close() {
            if (!accepting.compareAndSet(true, false)) {
                return;
            }
            try {
                Scope current = CURRENT_SCOPE.get();
                if (current != null && current.session == this) {
                    if (previousScope == null) {
                        CURRENT_SCOPE.remove();
                    } else {
                        CURRENT_SCOPE.set(previousScope);
                    }
                }
            } catch (RuntimeException ignored) {
                // 清理不能影响业务。
            }
        }

        private String nextSpanId() {
            return traceId + "-s" + spanSequence.incrementAndGet();
        }

        private void append(String type, Map<String, ?> fields, String spanId, String parentSpanId) {
            if (!accepting()) {
                return;
            }
            synchronized (events) {
                if (events.size() >= MAX_EVENTS) {
                    droppedEvents.incrementAndGet();
                    return;
                }
                events.add(new Event(sequence.incrementAndGet(), Instant.now(), safeText(type), spanId, parentSpanId,
                        sanitizeFields(fields)));
            }
        }
    }

    /**
     * 一个可计时的诊断区间。
     */
    public static final class Span implements AutoCloseable {
        private static final Span INACTIVE = new Span();
        private final Session session;
        private final Scope scope;
        private final Span parent;
        private final String type;
        private final String spanId;
        private final String parentSpanId;
        private final Instant startedAt;
        private final AtomicBoolean closed = new AtomicBoolean();
        private String status = "SUCCESS";
        private Map<String, ?> outcome = Map.of();

        private Span(Session session, Scope scope, Span parent, String type, Map<String, ?> fields) {
            this.session = session;
            this.scope = scope;
            this.parent = parent;
            this.type = safeText(type);
            this.spanId = session.nextSpanId();
            this.parentSpanId = parent == null ? null : parent.spanId;
            this.startedAt = Instant.now();
            this.outcome = fields == null ? Map.of() : fields;
        }

        private Span() {
            session = null;
            scope = null;
            parent = null;
            type = "inactive";
            spanId = null;
            parentSpanId = null;
            startedAt = null;
            closed.set(true);
        }

        private static Span inactive() {
            return INACTIVE;
        }

        private void recordStart() {
            Map<String, Object> fields = new LinkedHashMap<>();
            fields.put("startAt", startedAt.toString());
            fields.put("status", "STARTED");
            fields.putAll(outcome);
            session.append(type + ".start", fields, spanId, parentSpanId);
            outcome = Map.of();
        }

        /**
         * 标记成功并设置结束字段。
         *
         * @param fields 成功结果字段
         * @return 当前区间
         */
        public Span success(Map<String, ?> fields) {
            if (!closed.get()) {
                status = "SUCCESS";
                outcome = fields == null ? Map.of() : fields;
            }
            return this;
        }

        /**
         * 标记失败，只记录异常类型和已脱敏消息，不记录堆栈。
         *
         * @param throwable 失败异常
         * @return 当前区间
         */
        public Span failure(Throwable throwable) {
            if (!closed.get()) {
                status = "FAILURE";
                outcome = Map.of(
                        "exceptionType", throwable == null ? "unknown" : throwable.getClass().getName(),
                        "message", throwable == null ? "" : String.valueOf(throwable.getMessage())
                );
            }
            return this;
        }

        /**
         * 写入结束时间、耗时和状态，并恢复同线程父区间。
         */
        @Override
        public void close() {
            if (!closed.compareAndSet(false, true)) {
                return;
            }
            try {
                Instant endedAt = Instant.now();
                Map<String, Object> fields = new LinkedHashMap<>();
                fields.put("startAt", startedAt.toString());
                fields.put("endAt", endedAt.toString());
                fields.put("elapsedMillis", Duration.between(startedAt, endedAt).toMillis());
                fields.put("status", status);
                fields.putAll(outcome);
                session.append(type + ".end", fields, spanId, parentSpanId);
                if (CURRENT_SCOPE.get() == scope && scope.activeSpan == this) {
                    scope.activeSpan = parent;
                }
            } catch (RuntimeException ignored) {
                // 诊断采集不能影响业务。
            }
        }
    }

    /**
     * 诊断追踪的不可变快照。
     */
    public record Trace(String traceId, String label, List<Event> events, long droppedEvents) {
        /**
         * 复制事件列表，避免外部修改快照。
         */
        public Trace {
            events = List.copyOf(events);
        }
    }

    /**
     * 一条已脱敏诊断事件。
     */
    public record Event(long sequence, Instant timestamp, String type, String spanId,
                        String parentSpanId, Map<String, Object> fields) {
        /**
         * 复制字段，避免外部修改快照。
         */
        public Event {
            fields = Map.copyOf(fields);
        }
    }

    /**
     * 被截断的超长文本。
     */
    public record CapturedText(String value, int originalLength, boolean truncated) {
    }

    /** 跨线程传递的最小诊断上下文，不暴露会话内部可变状态。 */
    public record TraceContext(Session session, Span parentSpan) {
        private static TraceContext inactive() {
            return new TraceContext(null, null);
        }
    }

    /** 恢复工作线程原有诊断上下文。 */
    public static final class ScopeHandle implements AutoCloseable {
        private final Scope previous;
        private final boolean attached;

        private ScopeHandle(Scope previous, boolean attached) {
            this.previous = previous;
            this.attached = attached;
        }

        @Override
        public void close() {
            if (!attached) {
                return;
            }
            if (previous == null) {
                CURRENT_SCOPE.remove();
            } else {
                CURRENT_SCOPE.set(previous);
            }
        }
    }

    private static final class Scope {
        private final Session session;
        private final Scope previous;
        private Span activeSpan;

        private Scope(Session session, Scope previous) {
            this.session = session;
            this.previous = previous;
        }
    }
}
