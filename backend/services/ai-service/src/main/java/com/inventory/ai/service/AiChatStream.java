package com.inventory.ai.service;

import com.inventory.ai.service.AiChatService.Control;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/** 单个对话请求的SSE事件出口，负责心跳、进度和最终回答片段。 */
public final class AiChatStream {

    private static final long TIMEOUT_MILLIS = TimeUnit.MINUTES.toMillis(5);

    private final SseEmitter emitter = new SseEmitter(TIMEOUT_MILLIS);
    private final AtomicBoolean closed = new AtomicBoolean();
    private final AtomicLong sequence = new AtomicLong();
    private final ScheduledFuture<?> heartbeat;
    private String lastProgress;

    public AiChatStream(ScheduledExecutorService scheduler) {
        emitter.onCompletion(this::close);
        emitter.onTimeout(this::close);
        emitter.onError(error -> close());
        heartbeat = scheduler.scheduleAtFixedRate(
                () -> send("heartbeat", Map.of("timestamp", Instant.now().toString())),
                15, 15, TimeUnit.SECONDS
        );
    }

    /** 返回Controller直接交给Servlet容器的Emitter。 */
    public SseEmitter emitter() {
        return emitter;
    }

    /** 第一条事件返回会话ID，前端可在长任务结束前保存会话。 */
    public void session(String conversationId) {
        send("session", Map.of("conversationId", conversationId));
    }

    /** 诊断数据异步上传，链接需待本轮结束后查看；不发送任何密钥或正文。 */
    public void diagnostic(String url) {
        send("diagnostic", Map.of("url", url));
    }

    /** 连续相同进度不重复推送。 */
    public synchronized void progress(String message) {
        if (message == null || message.isBlank() || message.equals(lastProgress)) {
            return;
        }
        lastProgress = message;
        send("progress", Map.of("message", message));
    }

    /** 模型每产生一个回答片段就立即发送；连接关闭时中断上游生成。 */
    public void answerDelta(String delta) {
        if (delta == null || delta.isEmpty()) {
            return;
        }
        if (!send("answer_delta", Map.of("text", delta))) {
            throw new IllegalStateException("AI对话连接已关闭");
        }
    }

    /** 推送最小执行状态，不包含原有大型plan。 */
    public void execution(Control control) {
        if (control != null) {
            send("execution_state", control);
        }
    }

    /** 正常结束流。 */
    public void done() {
        if (send("done", Map.of())) {
            emitter.complete();
        }
        close();
    }

    /** 流建立后的异常统一通过error事件返回。 */
    public void error(int code, String message) {
        if (send("error", Map.of(
                "code", code,
                "message", message == null || message.isBlank() ? "AI服务暂时不可用，请稍后重试" : message
        ))) {
            emitter.complete();
        }
        close();
    }

    private synchronized boolean send(String name, Object data) {
        if (closed.get()) {
            return false;
        }
        try {
            emitter.send(SseEmitter.event()
                    .id(String.valueOf(sequence.incrementAndGet()))
                    .name(name)
                    .data(data));
            return true;
        } catch (IOException | IllegalStateException exception) {
            close();
            return false;
        }
    }

    private void close() {
        if (closed.compareAndSet(false, true) && heartbeat != null) {
            heartbeat.cancel(false);
        }
    }
}
