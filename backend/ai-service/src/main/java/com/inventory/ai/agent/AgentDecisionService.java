package com.inventory.ai.agent;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.inventory.ai.diagnostics.AiDiagnosticTrace;
import com.inventory.ai.resilience.ExternalDependencyIsolationExecutor;
import com.inventory.common.exception.BusinessException;
import com.inventory.common.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.deepseek.DeepSeekChatOptions;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/** 调用 Agent 决策模型，隔离原生工具消息与最终回答。 */
@Slf4j
@Component
@RequiredArgsConstructor
@EnableConfigurationProperties(AgentLoopProperties.class)
public class AgentDecisionService {

    private static final int MAX_MODEL_OUTPUT_LOG_CHARACTERS = 12000;
    private static final Set<String> ACCEPTED_FINISH_REASONS = Set.of("STOP", "TOOL_CALLS");
    private static final Pattern SENSITIVE_LOG_VALUE = Pattern.compile(
            "(?i)(\\\"?(?:password|token|secret|api[_-]?key|authorization)\\\"?\\s*[:=]\\s*[\\\"']?)([^\\s,\\\"'}]+)"
    );

    private final ObjectMapper objectMapper;
    private final ExternalDependencyIsolationExecutor isolationExecutor;
    private final AgentLoopProperties properties;

    /** 使用普通响应完成一次原生工具决策。 */
    public AgentDecision decide(ChatClient decisionClient, AgentWorkingMemory memory, ToolCallbackProvider tools,
                                String runId, String agentName, int currentStep, int maxSteps, boolean toolsAllowed) {
        return decideNative(decisionClient, memory, tools, runId, agentName, currentStep, maxSteps,
                toolsAllowed, false, ignored -> { });
    }

    /** 先收齐整轮 frame，再安全转发最终回答；工具参数不会进入 SSE。 */
    public AgentDecision decideStreaming(ChatClient decisionClient, AgentWorkingMemory memory, ToolCallbackProvider tools,
                                         String runId, String agentName, int currentStep, int maxSteps,
                                         boolean toolsAllowed, Consumer<String> deltaConsumer) {
        return decideNative(decisionClient, memory, tools, runId, agentName, currentStep, maxSteps,
                toolsAllowed, true, deltaConsumer == null ? ignored -> { } : deltaConsumer);
    }

    /** 原生工具调用只做模型选择，执行仍由 AgentLoopExecutor 负责。 */
    private AgentDecision decideNative(ChatClient client, AgentWorkingMemory memory, ToolCallbackProvider tools,
                                       String runId, String agentName, int step, int maxSteps, boolean toolsAllowed,
                                       boolean streaming, Consumer<String> answerConsumer) {
        String context = nativeContext(memory, step, maxSteps, toolsAllowed);
        ToolCallback[] callbacks = visibleCallbacks(tools, toolsAllowed);
        long started = System.currentTimeMillis();
        recordNativeRequest(runId, agentName, step, toolsAllowed, context, streaming, memory, callbacks);
        if (AgentTranscript.enabled()) {
            Map<String, Object> request = new java.util.LinkedHashMap<>();
            request.put("step", step);
            request.put("maxSteps", maxSteps);
            request.put("toolsAllowed", toolsAllowed);
            request.put("streaming", streaming);
            request.put("objective", AgentTranscript.abbreviate(context, 4000));
            request.put("tools", java.util.Arrays.stream(callbacks)
                    .map(callback -> callback.getToolDefinition().name()).toList());
            request.put("messages", AgentTranscript.describe(memory.nativeMessages()));
            AgentTranscript.record("request", request);
        }
        AiDiagnosticTrace.Span span = AiDiagnosticTrace.span("agent.decision",
                decisionSpanFields(runId, agentName, step, 1, toolsAllowed, streaming));
        try {
            NativeRound round = streaming ? streamNative(client, memory, context, callbacks)
                    : callNative(client, memory, context, callbacks);
            AgentDecision decision = nativeDecision(round, toolsAllowed);
            if (decision.action() == AgentAction.CALL_TOOL || decision.action() == AgentAction.CALL_TOOLS) {
                memory.beginNativeRound(round.assistant());
            }
            if (streaming && decision.action() == AgentAction.FINISH) answerConsumer.accept(decision.answer());
            recordNativeResult(runId, agentName, step, round, decision, System.currentTimeMillis() - started, streaming);
            if (AgentTranscript.enabled()) {
                Map<String, Object> response = new java.util.LinkedHashMap<>();
                response.put("step", step);
                response.put("finishReason", round.finishReason());
                response.put("action", decision.action().name());
                response.put("text", AgentTranscript.abbreviate(round.assistant().getText(), 4000));
                response.put("toolCalls", round.assistant().getToolCalls().stream().map(call -> Map.of(
                        "id", call.id() == null ? "" : call.id(),
                        "name", call.name() == null ? "" : call.name(),
                        "arguments", AgentTranscript.abbreviate(call.arguments(), 2000))).toList());
                AgentTranscript.record("response", response);
            }
            span.success(Map.of("action", decision.action().name(), "finishReason", round.finishReason()));
            return decision;
        } catch (RuntimeException exception) {
            recordDecisionFailure(runId, agentName, step, 1, exception, System.currentTimeMillis() - started, streaming);
            span.failure(exception);
            throw exception;
        } finally {
            span.close();
        }
    }

    /** 执行完整非流式模型调用。 */
    private NativeRound callNative(ChatClient client, AgentWorkingMemory memory, String context, ToolCallback[] callbacks) {
        ChatResponse response = isolationExecutor.executeAiProvider(() -> nativeRequest(client, memory, context, callbacks)
                .call().chatResponse());
        return collectNativeRound(response == null ? List.of() : List.of(response));
    }

    /** 收集全部流式 frame，避免末尾 usage frame 覆盖已聚合的工具调用。 */
    private NativeRound streamNative(ChatClient client, AgentWorkingMemory memory, String context, ToolCallback[] callbacks) {
        List<ChatResponse> frames = isolationExecutor.executeAiProvider(
                nativeRequest(client, memory, context, callbacks).stream().chatResponse()).collectList().block();
        return collectNativeRound(frames == null ? List.of() : frames);
    }

    /** 工具 schema 仅由 options 发送给 provider，不放入普通提示词。 */
    private ChatClient.ChatClientRequestSpec nativeRequest(ChatClient client, AgentWorkingMemory memory,
                                                           String context, ToolCallback[] callbacks) {
        return client.prompt().messages(List.of(new UserMessage(context))).messages(memory.nativeMessages())
                .options(DeepSeekChatOptions.builder().toolCallbacks(callbacks)
                        .internalToolExecutionEnabled(false).build());
    }

    /** 合并文本 delta，并以带 finish reason 的 frame 确定本轮最终工具调用。 */
    private NativeRound collectNativeRound(List<ChatResponse> frames) {
        if (frames == null || frames.isEmpty()) throw unavailable("AI模型未返回有效决策");
        StringBuilder content = new StringBuilder();
        AssistantMessage terminal = null;
        String reason = null;
        Usage lastUsage = null;
        boolean sawToolCalls = false;
        for (ChatResponse frame : frames) {
            if (frame == null) continue;
            Usage usage = frame.getMetadata() == null ? null : frame.getMetadata().getUsage();
            if (hasUsage(usage)) lastUsage = usage;
            if (frame.getResults() == null || frame.getResults().isEmpty()) continue;
            AssistantMessage assistant = frame.getResult().getOutput();
            if (assistant != null && assistant.getToolCalls() != null && !assistant.getToolCalls().isEmpty()) sawToolCalls = true;
            if (assistant != null && assistant.getText() != null) content.append(assistant.getText());
            String finish = frame.getResult().getMetadata() == null ? null : frame.getResult().getMetadata().getFinishReason();
            if (finish == null || finish.isBlank()) continue;
            finish = finish.trim().toUpperCase(Locale.ROOT);
            if (!ACCEPTED_FINISH_REASONS.contains(finish)) throw protocol("模型结束原因不被接受：" + finish);
            if (reason != null) throw protocol("同一决策轮出现多个结束响应");
            reason = finish;
            terminal = assistant;
        }
        if (reason == null || terminal == null) throw protocol("模型未返回 STOP 或 TOOL_CALLS 结束响应");
        List<AssistantMessage.ToolCall> calls = terminal.getToolCalls();
        if ("TOOL_CALLS".equals(reason)) validateNativeCallIds(calls);
        if ("STOP".equals(reason) && sawToolCalls) throw protocol("STOP 响应不能携带工具调用");
        AssistantMessage original = frames.size() == 1 ? terminal : AssistantMessage.builder().content(content.toString())
                .toolCalls(calls == null ? List.of() : calls).build();
        return new NativeRound(original, reason, lastUsage);
    }

    /** 禁止补造或混用 tool call id，保证后续 ToolResponse 的关联正确。 */
    private void validateNativeCallIds(List<AssistantMessage.ToolCall> calls) {
        if (calls == null || calls.isEmpty()) throw protocol("TOOL_CALLS 响应缺少工具调用");
        Set<String> ids = new HashSet<>();
        for (AssistantMessage.ToolCall call : calls) {
            if (call == null || call.id() == null || call.id().isBlank()) throw protocol("工具调用缺少 id");
            if (!ids.add(call.id())) throw protocol("工具调用 id 重复");
            if (!"function".equals(call.type()) || call.name() == null || call.name().isBlank()) {
                throw protocol("工具调用协议不完整");
            }
        }
    }

    /** 映射为既有内部 AgentDecision，不将其协议暴露给模型。 */
    private AgentDecision nativeDecision(NativeRound round, boolean toolsAllowed) {
        if ("STOP".equals(round.finishReason())) {
            String answer = round.assistant().getText();
            if (answer == null || answer.isBlank()) throw protocol("STOP 响应缺少回答正文");
            if (looksLikeToolMarkup(answer)) {
                throw protocol("最终回答里出现工具调用标记，判定为模型侧协议异常");
            }
            return new AgentDecision(AgentAction.FINISH, "完成本轮回答", null, null, answer.trim(), null, false);
        }
        if (!toolsAllowed) throw protocol("工具预算已用完，模型仍请求工具调用");
        List<AgentDecision.ToolCall> calls = round.assistant().getToolCalls().stream().map(call ->
                new AgentDecision.ToolCall(call.name(), call.name(), parseNativeArguments(call.arguments()), call.id())).toList();
        if (calls.size() == 1) {
            AgentDecision.ToolCall call = calls.get(0);
            return new AgentDecision(AgentAction.CALL_TOOL, call.purpose(), call.toolName(), call.toolArguments(),
                    null, null, false, call.id());
        }
        return new AgentDecision(AgentAction.CALL_TOOLS, "执行多个工具调用", null, null, null, calls, true);
    }

    /**
     * 模型在没有工具可用时会退化成用正文写工具调用（DeepSeek 的 DSML 标记）。
     * 这类内容不能作为回答推给用户，按协议异常处理并交给上层降级。
     */
    private static boolean looksLikeToolMarkup(String answer) {
        return answer.contains("DSML") || answer.contains("<｜｜") || answer.contains("invoke name=");
    }

    /** 非对象或损坏 JSON 保留为 TextNode，由执行层拒绝该单项，禁止擅自修复参数。 */
    private JsonNode parseNativeArguments(String arguments) {
        if (arguments == null) return objectMapper.getNodeFactory().textNode("");
        try {
            JsonNode parsed = objectMapper.readTree(arguments);
            return parsed != null && parsed.isObject() ? parsed : objectMapper.getNodeFactory().textNode(arguments);
        } catch (JsonProcessingException exception) {
            return objectMapper.getNodeFactory().textNode(arguments);
        }
    }

    /** 只补本轮预算提示，不额外生成规划或摘要。 */
    private String nativeContext(AgentWorkingMemory memory, int step, int maxSteps, boolean toolsAllowed) {
        return memory.renderNativeContext() + "\n\n这是第 " + step + "/" + maxSteps + " 个决策步骤。"
                + (toolsAllowed
                ? "请根据可信上下文决定是否调用已提供工具，或直接给出最终回答。"
                : "本次任务的执行预算已用完，不能再调用任何工具。请只根据已经取得的证据直接作答："
                + "先说明任务较大、部分内容未能核实，再给出基于现有数据的初步判断和下一步建议。"
                + "不要在正文里输出、模拟或描述任何工具调用。");
    }

    /** 预算耗尽时清空 API 工具列表，权限和挂载已由上层筛选。 */
    private ToolCallback[] visibleCallbacks(ToolCallbackProvider tools, boolean toolsAllowed) {
        return !toolsAllowed || tools == null || tools.getToolCallbacks() == null ? new ToolCallback[0] : tools.getToolCallbacks();
    }

    /** usage 是累计值，保存最后有效值而非逐帧相加。 */
    private boolean hasUsage(Usage usage) {
        return usage != null && (usage.getNativeUsage() != null || positive(usage.getPromptTokens())
                || positive(usage.getCompletionTokens()) || positive(usage.getTotalTokens()));
    }

    /** 兼容框架的空 usage 默认零值。 */
    private boolean positive(Integer value) {
        return value != null && value > 0;
    }

    /** 空供应商响应按服务不可用处理。 */
    private BusinessException unavailable(String message) {
        return new BusinessException(ErrorCode.SERVICE_UNAVAILABLE.getCode(), message);
    }

    /** 异常结束不是正常答复，交循环的既有失败处理。 */
    private IllegalArgumentException protocol(String message) {
        return new IllegalArgumentException("原生工具调用协议错误：" + message);
    }

    /** 原生输出诊断沿用既有脱敏和长度限制。 */
    private String safeModelOutput(String raw) {
        if (raw == null) return "<null>";
        String redacted = SENSITIVE_LOG_VALUE.matcher(raw).replaceAll("$1***");
        return redacted.length() <= MAX_MODEL_OUTPUT_LOG_CHARACTERS ? redacted
                : redacted.substring(0, MAX_MODEL_OUTPUT_LOG_CHARACTERS) + "...[已截断]";
    }

    /** 记录原生调用输入；工具 schema 由 provider options 承载，追踪仅保留工具名称。 */
    private void recordNativeRequest(String runId, String agentName, int step, boolean toolsAllowed,
                                     String context, boolean streaming, AgentWorkingMemory memory,
                                     ToolCallback[] callbacks) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("runId", runId);
        fields.put("agent", agentName);
        fields.put("step", step);
        fields.put("toolsAllowed", toolsAllowed);
        fields.put("streaming", streaming);
        fields.put("activeSkillIds", memory.activeSkillIds());
        fields.put("availableTools", Arrays.stream(callbacks).map(item -> item.getToolDefinition().name()).toList());
        fields.put("userPrompt", context);
        AiDiagnosticTrace.event("agent.decision.request", fields);
    }

    /** 记录供应商返回的真实结束原因、最后有效 usage 及原始工具调用。 */
    private void recordNativeResult(String runId, String agentName, int step, NativeRound round,
                                    AgentDecision decision, long elapsedMillis, boolean streaming) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("runId", runId);
        fields.put("agent", agentName);
        fields.put("step", step);
        fields.put("streaming", streaming);
        fields.put("elapsedMillis", elapsedMillis);
        fields.put("finishReason", round.finishReason());
        fields.put("usage", usageFields(round.usage()));
        fields.put("rawToolCalls", safeModelOutput(String.valueOf(round.assistant().getToolCalls())));
        fields.put("rawOutput", safeModelOutput(round.assistant().getText()));
        fields.put("action", decision.action().name());
        AiDiagnosticTrace.event("agent.decision.result", fields);
    }

    /** 向追踪输出最后有效的供应商用量。 */
    private Map<String, Object> usageFields(Usage usage) {
        if (usage == null) return Map.of();
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("promptTokens", usage.getPromptTokens());
        fields.put("completionTokens", usage.getCompletionTokens());
        fields.put("totalTokens", usage.getTotalTokens());
        return fields;
    }

    /** 记录供应商或流式链路失败，避免只留下空输出而无法判断故障位置。 */
    private void recordDecisionFailure(String runId, String agentName, int step, int attempt,
                                       RuntimeException exception, long elapsedMillis, boolean streaming) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("runId", runId);
        fields.put("agent", agentName);
        fields.put("step", step);
        fields.put("attempt", attempt);
        fields.put("streaming", streaming);
        fields.put("elapsedMillis", elapsedMillis);
        fields.put("exception", exception.getClass().getSimpleName());
        fields.put("message", exception.getMessage() == null ? "" : exception.getMessage());
        AiDiagnosticTrace.event("agent.decision.failure", fields);
    }

    /** 决策区间的公共关联字段；使用可变 Map 避免可空内容触发 Map.of 异常。 */
    private Map<String, Object> decisionSpanFields(String runId, String agentName, int step, int attempt,
                                                    boolean toolsAllowed, boolean streaming) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("runId", runId);
        fields.put("agent", agentName);
        fields.put("step", step);
        fields.put("attempt", attempt);
        fields.put("toolsAllowed", toolsAllowed);
        fields.put("streaming", streaming);
        return fields;
    }

    /** 单轮 provider 输出的稳定快照。 */
    private record NativeRound(AssistantMessage assistant, String finishReason, Usage usage) {
    }
}
