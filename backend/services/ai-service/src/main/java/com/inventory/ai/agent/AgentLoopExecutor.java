package com.inventory.ai.agent;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.inventory.ai.diagnostics.AiDiagnosticTrace;
import com.inventory.ai.skill.AgentSkillRegistry;
import com.inventory.ai.skill.AgentSkillTool;
import com.inventory.common.exception.BusinessException;
import com.inventory.common.UserContext;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * 显式 Agent 循环。
 *
 * <p>模型一次提出原生工具调用或回答，Java 负责校验、执行工具、登记证据和控制结束条件。</p>
 */
@Slf4j
@Component
public class AgentLoopExecutor {

    /** 调查 Agent 至少需要一次查数、一次自身收尾和一次主 Agent 收尾。 */
    /**
     * 可并行执行的只读查询。
     *
     * <p>只包含预设查询与知识检索：前者走索引且返回行数受 LIMIT 约束，后者无写副作用。
     * {@code query_analytics} 不在其中——自由 SQL 的扫描量不受 LIMIT 约束，
     * 并发几条大查询会压垮数据库，分析场景本身也是「看一步结果再决定下一步」。</p>
     */
    private static final Set<String> PARALLEL_READ_ONLY_TOOLS = Set.of(
            "query_sales_summary", "query_sales_orders", "query_sales_order_detail",
            "query_contract_list", "query_inventory_snapshot", "query_low_stock_alerts",
            "query_expiry_alerts", "query_slow_moving", "query_purchase_summary",
            "query_purchase_orders", "query_purchase_in_transit", "query_purchase_order_detail",
            "query_product_catalog", "search_knowledge");
    private final AgentDecisionService decisionService;
    private final ObjectMapper objectMapper;
    private final AgentLoopProperties properties;
    private final AgentSkillRegistry skillRegistry;
    private final Executor batchToolExecutor;
    private final ThreadLocal<ExecutionBudget> activeBudget = new ThreadLocal<>();
    private final ThreadLocal<ProgressListener> activeProgress = new ThreadLocal<>();

    /** 生产注入独立有界线程池。 */
    @Autowired
    public AgentLoopExecutor(AgentDecisionService decisionService, ObjectMapper objectMapper,
                             AgentLoopProperties properties, AgentSkillRegistry skillRegistry,
                             @Qualifier("agentBatchToolExecutor") Executor batchToolExecutor) {
        this.decisionService = decisionService;
        this.objectMapper = objectMapper;
        this.properties = properties;
        this.skillRegistry = skillRegistry;
        this.batchToolExecutor = batchToolExecutor;
    }

    /** 保持既有单元测试直接同步执行，不创建额外线程。 */
    public AgentLoopExecutor(AgentDecisionService decisionService, ObjectMapper objectMapper,
                             AgentLoopProperties properties, AgentSkillRegistry skillRegistry) {
        this(decisionService, objectMapper, properties, skillRegistry, Runnable::run);
    }

    /** 主 Agent 在结束决策中直接流式转发最终回答。 */
    public String runDetailed(
            String agentName, ChatClient decisionClient, ToolCallbackProvider tools,
            String objective, String conversationContext, int maxSteps,
            ProgressListener progressListener, Consumer<String> answerDeltaListener
    ) {
        Map<String, ToolCallback> callbacks = indexTools(tools);
        ExecutionBudget budget = new ExecutionBudget(
                properties.getMaxTotalDecisions(), properties.getMaxToolCalls(), properties.getTaskTimeoutMillis());
        // 并行工具的工作线程通过 ThreadLocal 取得同一份预算与进度监听。
        activeBudget.set(budget);
        activeProgress.set(progressListener == null ? ProgressListener.NOOP : progressListener);
        try {
            return runWithinBudget(agentName, decisionClient, tools, objective,
                    conversationContext, maxSteps, callbacks, budget, answerDeltaListener);
        } finally {
            activeBudget.remove();
            activeProgress.remove();
        }
    }

    /** 在本次任务的共享预算内运行决策循环。 */
    private String runWithinBudget(
            String agentName, ChatClient decisionClient, ToolCallbackProvider tools,
            String objective, String conversationContext, int maxSteps,
            Map<String, ToolCallback> callbacks, ExecutionBudget budget,
            Consumer<String> answerDeltaListener
    ) {
        String runId = UUID.randomUUID().toString();
        Map<String, Object> runFields = new LinkedHashMap<>();
        runFields.put("runId", runId);
        runFields.put("taskId", budget.taskId);
        runFields.put("agent", agentName);
        runFields.put("objective", objective == null ? "" : objective);
        runFields.put("conversationContext", conversationContext == null ? "" : conversationContext);
        runFields.put("maxSteps", maxSteps);
        runFields.put("remainingMillis", budget.remainingMillis());
        AiDiagnosticTrace.event("agent.run.started", runFields);
        AiDiagnosticTrace.Span runSpan = AiDiagnosticTrace.span("agent.run", runFields);
        try {
        AgentWorkingMemory memory = new AgentWorkingMemory(
                objective,
                conversationContext,
                properties
        );
        memory.activateTools("main".equals(agentName)
                ? skillRegistry.initialToolNames(callbacks.keySet()) : callbacks.keySet());
        // 工作流只按本次角色已获准的工具发现；不增加业务工具或权限。
        if ("main".equals(agentName) && !skillRegistry.availableSkills(callbacks.keySet()).isEmpty()) {
            AgentSkillTool skillTool = new AgentSkillTool(skillRegistry, memory, objectMapper,
                    callbacks.keySet());
            if (callbacks.putIfAbsent("load_skill", skillTool) != null) {
                throw new IllegalStateException("Agent工具名称重复：load_skill");
            }
            memory.activateTools(List.of("load_skill"));
            tools = ToolCallbackProvider.from(callbacks.values().toArray(ToolCallback[]::new));
        }
        int effectiveMaxSteps = Math.min(maxSteps, budget.remaining());
        if (effectiveMaxSteps <= 0) {
            recordRunFallback(runId, agentName, "共享决策预算不足", memory);
            return emitAnswer(budgetFallback(memory), answerDeltaListener);
        }

        for (int step = 1; step <= effectiveMaxSteps; step++) {
            if (!budget.tryConsumeDecision()) {
                recordRunFallback(runId, agentName, "决策预算耗尽", memory);
                return emitAnswer(budgetFallback(memory), answerDeltaListener);
            }
            // 工具执行后还需要一次模型决策来观察结果并收尾，所以最后一步只允许直接作答。
            boolean toolsAllowed = step < effectiveMaxSteps
                    && budget.hasToolCalls() && budget.remainingMillis() > 0;
            AgentDecision decision;
            boolean[] answerStarted = {false};
            try {
                ToolCallbackProvider visibleTools = activeToolProvider(tools, callbacks, memory);
                if (answerDeltaListener == null) {
                    decision = decisionService.decide(decisionClient, memory, visibleTools, runId,
                            agentName, step, effectiveMaxSteps, toolsAllowed);
                } else {
                    decision = decisionService.decideStreaming(decisionClient, memory, visibleTools, runId,
                            agentName, step, effectiveMaxSteps, toolsAllowed, delta -> {
                                answerStarted[0] = true;
                                answerDeltaListener.accept(delta);
                            });
                }
            } catch (RuntimeException exception) {
                // 已发出回答片段时不能再补发兜底文案，否则前端会得到拼接的假回答。
                if (answerStarted[0]) {
                    throw exception;
                }
                if (!toolsAllowed) {
                    log.warn("Agent最后收尾失败，runId={}，agent={}，maxSteps={}",
                            runId, agentName, effectiveMaxSteps, exception);
                    recordRunFallback(runId, agentName, "最后收尾决策失败", memory);
                    return emitAnswer(finalizationFailure(memory), answerDeltaListener);
                }
                throw exception;
            }
            recordDecision(runId, agentName, step, decision, toolsAllowed, budget.remaining());
            log.info("Agent步骤决策，runId={}，agent={}，step={}，action={}，tool={}，toolsAllowed={}，remainingDecisions={}",
                    runId, agentName, step, decision.action(), decision.toolName(),
                    toolsAllowed, budget.remaining());

            if (!toolsAllowed && (decision.action() == AgentAction.CALL_TOOL
                    || decision.action() == AgentAction.CALL_TOOLS)) {
                recordRunFallback(runId, agentName, "工具预算或当前循环步数不足", memory);
                return emitAnswer(budgetFallback(memory), answerDeltaListener);
            }

            switch (decision.action()) {
                case FINISH, ASK_USER -> {
                    Map<String, Object> fields = new LinkedHashMap<>();
                    fields.put("runId", runId);
                    fields.put("agent", agentName);
                    fields.put("outcome", decision.action().name());
                    fields.put("evidenceCount", memory.evidenceCount());
                    fields.put("totalDecisionsUsed", budget.decisionLimit - budget.remaining());
                    fields.put("totalToolCallsUsed", budget.toolCalls.get());
                    AiDiagnosticTrace.event("agent.run.completed", fields);
                    return decision.answer();
                }
                case CALL_TOOL -> executeTool(
                        runId, agentName, decision, callbacks, memory, budget);
                case CALL_TOOLS -> executeBatchTools(runId, agentName, decision, callbacks, memory, budget);
            }
            memory.completeNativeRound();
        }
        recordRunFallback(runId, agentName, "达到当前循环最大步骤", memory);
        return emitAnswer(budgetFallback(memory), answerDeltaListener);
        } catch (RuntimeException exception) {
            runSpan.failure(exception);
            throw exception;
        } finally {
            runSpan.close();
        }
    }

    /** Java 兜底结果没有模型流，仍通过同一回答事件通知前端。 */
    private String emitAnswer(String answer, Consumer<String> answerDeltaListener) {
        if (answerDeltaListener != null) {
            answerDeltaListener.accept(answer);
        }
        return answer;
    }

    private void executeTool(
            String runId,
            String agentName,
            AgentDecision decision,
            Map<String, ToolCallback> callbacks,
            AgentWorkingMemory memory,
            ExecutionBudget budget
    ) {
        memory.selectNativeCall(decision.toolCallId());
        String arguments = writeArguments(decision);
        recordToolRequest(runId, agentName, decision, arguments);
        if (decision.toolArguments() == null || !decision.toolArguments().isObject()) {
            memory.addEvidence(decision.purpose(), decision.toolName(), arguments,
                    applyFailure(memory, decision.toolName(), new ToolFailure("PARAMETER", "工具参数必须是完整 JSON 对象，本项未执行", false)), false);
            return;
        }
        ToolCallback callback = callbacks.get(decision.toolName());
        if (callback == null) {
            memory.addEvidence(
                    decision.purpose(),
                    decision.toolName(),
                    arguments,
                    "工具不存在或当前 Agent 无权使用",
                    false
            );
            recordToolSkipped(runId, agentName, decision.toolName(), "工具不存在或当前 Agent 无权使用");
            return;
        }
        if (!memory.isToolActive(decision.toolName())) {
            memory.addEvidence(decision.purpose(), decision.toolName(), arguments,
                    "工具未挂载、无权使用或本任务不可用；按已有失败指导停止该操作", false);
            recordToolSkipped(runId, agentName, decision.toolName(), "工具未挂载或当前 Agent 无权使用");
            return;
        }
        if (callback instanceof AgentSkillTool) {
            if (!budget.tryConsumeToolCall()) {
                memory.addSkillFeedback("本轮工具调用次数已达上限，请使用已加载的指导和已有证据完成回答。");
                recordToolSkipped(runId, agentName, decision.toolName(), "工具调用次数已达上限");
                return;
            }
            executeSkill(runId, agentName, decision, arguments, callback, memory);
            return;
        }
        if (!memory.registerCall(decision.toolName(), arguments)) {
            memory.addEvidence(
                    decision.purpose(),
                    decision.toolName(),
                    arguments,
                    memory.duplicateFeedback(decision.toolName(), arguments),
                    false
            );
            recordToolSkipped(runId, agentName, decision.toolName(), "完全相同的工具调用已执行过");
            return;
        }
        if (!budget.tryConsumeToolCall()) {
            memory.addEvidence(decision.purpose(), decision.toolName(), arguments,
                    "本轮工具调用次数已达上限，请使用已有证据形成结论", false);
            recordToolSkipped(runId, agentName, decision.toolName(), "工具调用次数已达上限");
            return;
        }

        long start = System.currentTimeMillis();
        AiDiagnosticTrace.Span toolSpan = AiDiagnosticTrace.span("agent.tool", Map.of("runId", runId,
                "taskId", budget.taskId, "agent", agentName, "tool", decision.toolName()));
        try {
            ProgressListener progress = activeProgress.get();
            if (progress != null) {
                progress.onToolStarted(agentName, decision.toolName());
            }
            String result = callReadWithRetry(callback, arguments, decision.toolName(), budget.remainingMillis(), budget, runId);
            boolean success = successfulToolResult(result);
            String evidenceId = memory.addEvidence(
                    decision.purpose(),
                    decision.toolName(),
                    arguments,
                    result == null || result.isBlank() ? "工具未返回内容" : result,
                    success
            );
            if (AgentTranscript.enabled()) {
                Map<String, Object> tool = new LinkedHashMap<>();
                tool.put("tool", decision.toolName());
                tool.put("arguments", AgentTranscript.abbreviate(arguments, 2000));
                tool.put("success", success);
                tool.put("evidence", evidenceId);
                tool.put("result", AgentTranscript.abbreviate(
                        result == null || result.isBlank() ? "工具未返回内容" : result, 4000));
                AgentTranscript.record("tool", tool);
            }
            log.info("Agent工具执行完成，runId={}，agent={}，tool={}，evidence={}，耗时={}ms",
                    runId,
                    agentName,
                    decision.toolName(),
                    evidenceId,
                    System.currentTimeMillis() - start);
            recordToolResult(runId, agentName, decision.toolName(), result,
                    System.currentTimeMillis() - start, success, success ? "" : "子任务未取得完整核实结果");
        } catch (RuntimeException exception) {
            if (toolSpan != null) toolSpan.failure(exception);
            ToolFailure failure = classifyFailure(exception, decision.toolName());
            String feedback = applyFailure(memory, decision.toolName(), failure);
            String evidenceId = memory.addEvidence(
                    decision.purpose(),
                    decision.toolName(),
                    arguments,
                    feedback,
                    failure.type().equals("NOT_FOUND")
            );
            log.warn("Agent工具执行失败，runId={}，agent={}，tool={}，evidence={}，耗时={}ms，异常类型={}",
                    runId,
                    agentName,
                    decision.toolName(),
                    evidenceId,
                    System.currentTimeMillis() - start,
                    exception.getClass().getSimpleName());
            recordToolResult(runId, agentName, decision.toolName(), null,
                    System.currentTimeMillis() - start, failure.type().equals("NOT_FOUND"), feedback);
        } finally {
            if (toolSpan != null) toolSpan.close();
        }
    }

    /** 批量调用仅并行独立白名单查询，主线程统一完成权限、预算、去重和证据写入。 */
    private void executeBatchTools(String runId, String agentName, AgentDecision batch,
                                   Map<String, ToolCallback> callbacks, AgentWorkingMemory memory,
                                   ExecutionBudget budget) {
        List<AgentDecision> calls = batch.calls().stream()
                .map(call -> new AgentDecision(AgentAction.CALL_TOOL, call.purpose(), call.toolName(),
                        call.toolArguments(), null, null, false, call.id()))
                .toList();
        if (calls.size() > properties.getMaxBatchCalls()) {
            calls.forEach(call -> {
                memory.selectNativeCall(call.toolCallId());
                memory.addEvidence(call.purpose(), call.toolName(), writeArguments(call),
                        "本次工具数量超过批量上限，本项未执行，请减少调用数量", false);
            });
            return;
        }
        if (calls.size() > 1 && calls.stream().anyMatch(call -> callbacks.get(call.toolName()) instanceof AgentSkillTool)) {
            memory.addSkillFeedback("Skill 必须单独加载，加载后再决定后续工具。");
            calls.forEach(call -> recordToolSkipped(runId, agentName, call.toolName(), "Skill 不能混入批量调用"));
            return;
        }
        boolean parallel = Boolean.TRUE.equals(batch.parallel()) && calls.size() > 1
                && calls.stream().allMatch(call -> PARALLEL_READ_ONLY_TOOLS.contains(call.toolName()));
        AiDiagnosticTrace.event("agent.tools.batch", Map.of("runId", runId, "agent", agentName,
                "requestedParallel", Boolean.TRUE.equals(batch.parallel()), "effectiveParallel", parallel,
                "tools", calls.stream().map(AgentDecision::toolName).toList()));
        if (!parallel) {
            calls.forEach(call -> executeTool(runId, agentName, call, callbacks, memory, budget));
            return;
        }
        List<PreparedToolCall> prepared = new ArrayList<>();
        for (AgentDecision call : calls) {
            memory.selectNativeCall(call.toolCallId());
            String arguments = writeArguments(call);
            recordToolRequest(runId, agentName, call, arguments);
            ToolCallback callback = callbacks.get(call.toolName());
            if (call.toolArguments() == null || !call.toolArguments().isObject()) {
                memory.addEvidence(call.purpose(), call.toolName(), arguments,
                        applyFailure(memory, call.toolName(), new ToolFailure("PARAMETER", "工具参数必须是完整 JSON 对象，本项未执行", false)), false);
            } else if (callback == null || !memory.isToolActive(call.toolName()) || callback instanceof AgentSkillTool) {
                memory.addEvidence(call.purpose(), call.toolName(), arguments, "工具未挂载或当前 Agent 无权使用", false);
                recordToolSkipped(runId, agentName, call.toolName(), "工具未挂载或当前 Agent 无权使用");
            } else if (!memory.registerCall(call.toolName(), arguments)) {
                memory.addEvidence(call.purpose(), call.toolName(), arguments,
                        memory.duplicateFeedback(call.toolName(), arguments), false);
                recordToolSkipped(runId, agentName, call.toolName(), "完全相同的工具调用已执行过");
            } else if (!budget.tryConsumeToolCall()) {
                memory.addEvidence(call.purpose(), call.toolName(), arguments,
                        "本轮工具调用次数已达上限，请使用已有证据形成结论", false);
                recordToolSkipped(runId, agentName, call.toolName(), "工具调用次数已达上限");
            } else {
                prepared.add(new PreparedToolCall(call, callback, arguments));
            }
        }
        if (prepared.isEmpty()) {
            return;
        }
        List<SubmittedToolCall> tasks = new ArrayList<>();
        WorkerContext context = WorkerContext.capture(activeBudget.get(), activeProgress.get());
        for (PreparedToolCall call : prepared) {
            ProgressListener progress = activeProgress.get();
            if (progress != null) {
                progress.onToolStarted(agentName, call.decision().toolName());
            }
            long retryMillis = Math.min(budget.remainingMillis(), properties.getParallelToolTimeoutMillis());
            long submittedAt = System.nanoTime();
            FutureTask<ToolInvocationResult> task = new FutureTask<>(() -> invokeTool(runId, agentName, call, context,
                    Math.max(0, retryMillis - TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - submittedAt)), budget));
            try {
                batchToolExecutor.execute(task);
                tasks.add(new SubmittedToolCall(call, task, submittedAt));
            } catch (RuntimeException exception) {
                FutureTask<ToolInvocationResult> rejected = new FutureTask<>(() -> ToolInvocationResult.failure(exception, 0));
                rejected.run();
                tasks.add(new SubmittedToolCall(call, rejected, submittedAt));
            }
        }
        long timeoutMillis = properties.getParallelToolTimeoutMillis();
        for (SubmittedToolCall submitted : tasks) {
            FutureTask<ToolInvocationResult> task = submitted.task();
            PreparedToolCall call = submitted.call();
            long elapsedBeforeWait = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - submitted.submittedAt());
            long remainingTimeout = timeoutMillis - elapsedBeforeWait;
            try {
                if (remainingTimeout <= 0 && !task.isDone()) {
                    throw new java.util.concurrent.TimeoutException();
                }
                ToolInvocationResult result = task.get(Math.max(remainingTimeout, 0), TimeUnit.MILLISECONDS);
                recordBatchResult(runId, agentName, call, memory, result,
                        TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - submitted.submittedAt()));
            } catch (java.util.concurrent.TimeoutException exception) {
                task.cancel(true);
                recordBatchResult(runId, agentName, call, memory,
                        ToolInvocationResult.timedOut(), TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - submitted.submittedAt()));
            } catch (InterruptedException exception) {
                task.cancel(true);
                tasks.forEach(pending -> pending.task().cancel(true));
                Thread.currentThread().interrupt();
                recordBatchResult(runId, agentName, call, memory,
                        ToolInvocationResult.failure(exception, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - submitted.submittedAt())),
                        TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - submitted.submittedAt()));
                return;
            } catch (Exception exception) {
                recordBatchResult(runId, agentName, call, memory,
                        ToolInvocationResult.failure(exception, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - submitted.submittedAt())), TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - submitted.submittedAt()));
            }
        }
    }

    private ToolInvocationResult invokeTool(String runId, String agentName,
                                            PreparedToolCall call, WorkerContext context, long retryMillis, ExecutionBudget budget) {
        Long previousUserId = UserContext.getUserId();
        Long previousRoleId = UserContext.getRoleId();
        Long previousMerchantId = UserContext.getMerchantId();
        Map<String, String> previousMdc = MDC.getCopyOfContextMap();
        ExecutionBudget previousBudget = activeBudget.get();
        ProgressListener previousProgress = activeProgress.get();
        try (AiDiagnosticTrace.ScopeHandle ignored = AiDiagnosticTrace.attach(context.traceContext())) {
            context.applyUser();
            activeBudget.set(context.budget());
            activeProgress.set(context.progress());
            if (context.mdc() == null) MDC.clear(); else MDC.setContextMap(context.mdc());
            try (AiDiagnosticTrace.Span span = AiDiagnosticTrace.span(
                    "agent.tool", Map.of(
                    "runId", runId, "taskId", budget.taskId, "agent", agentName,
                    "tool", call.decision().toolName()))) {
                long started = System.nanoTime();
                try {
                    return ToolInvocationResult.success(callReadWithRetry(call.callback(), call.arguments(),
                                    call.decision().toolName(), retryMillis, budget, runId),
                            TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started));
                } catch (RuntimeException exception) {
                    span.failure(exception);
                    return ToolInvocationResult.failure(exception,
                            TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started));
                }
            } finally {
                UserContext.clear();
                UserContext.setUserId(previousUserId);
                UserContext.setRoleId(previousRoleId);
                UserContext.setMerchantId(previousMerchantId);
                if (previousMdc == null) MDC.clear(); else MDC.setContextMap(previousMdc);
                if (previousBudget == null) activeBudget.remove(); else activeBudget.set(previousBudget);
                if (previousProgress == null) activeProgress.remove(); else activeProgress.set(previousProgress);
            }
        }
    }

    private void recordBatchResult(String runId, String agentName, PreparedToolCall call,
                                   AgentWorkingMemory memory, ToolInvocationResult result, long elapsedMillis) {
        memory.selectNativeCall(call.decision().toolCallId());
        if (result.timeout()) {
            String failure = applyFailure(memory, call.decision().toolName(),
                    new ToolFailure("SERVICE", "工具执行超时，查询期限已耗尽", false));
            memory.addEvidence(call.decision().purpose(), call.decision().toolName(), call.arguments(),
                    failure, false);
            recordToolResult(runId, agentName, call.decision().toolName(), null, elapsedMillis, false, failure);
            return;
        }
        if (result.exception() != null) {
            ToolFailure category = classifyFailure(result.exception(), call.decision().toolName());
            String failure = applyFailure(memory, call.decision().toolName(), category);
            boolean normalResult = category.type().equals("NOT_FOUND");
            memory.addEvidence(call.decision().purpose(), call.decision().toolName(), call.arguments(), failure, normalResult);
            recordToolResult(runId, agentName, call.decision().toolName(), null, result.elapsedMillis(), normalResult, failure);
            return;
        }
        String content = result.content();
        boolean success = successfulToolResult(content);
        memory.addEvidence(call.decision().purpose(), call.decision().toolName(), call.arguments(),
                content == null || content.isBlank() ? "工具未返回内容" : content,
                success);
        recordToolResult(runId, agentName, call.decision().toolName(), content, result.elapsedMillis(), success,
                success ? "" : "子任务未取得完整核实结果");
        if (AgentTranscript.enabled()) {
            Map<String, Object> tool = new LinkedHashMap<>();
            tool.put("tool", call.decision().toolName());
            tool.put("arguments", AgentTranscript.abbreviate(call.arguments(), 2000));
            tool.put("success", success);
            tool.put("parallel", true);
            tool.put("result", AgentTranscript.abbreviate(
                    content == null || content.isBlank() ? "工具未返回内容" : content, 4000));
            AgentTranscript.record("tool", tool);
        }
    }

    private boolean successfulToolResult(String content) {
        return content != null && !content.isBlank();
    }

    private ToolCallbackProvider activeToolProvider(ToolCallbackProvider original,
                                                    Map<String, ToolCallback> callbacks,
                                                    AgentWorkingMemory memory) {
        Collection<ToolCallback> active = callbacks.values().stream()
                .filter(callback -> memory.isToolActive(callback.getToolDefinition().name()))
                .toList();
        return active.size() == callbacks.size() ? original
                : ToolCallbackProvider.from(active.toArray(ToolCallback[]::new));
    }

    /** 加载指导与业务取数分离，重复加载返回成功提示但不制造业务证据。 */
    private void executeSkill(String runId, String agentName, AgentDecision decision,
                              String arguments, ToolCallback callback, AgentWorkingMemory memory) {
        long start = System.currentTimeMillis();
        try {
            ProgressListener progress = activeProgress.get();
            if (progress != null) {
                progress.onToolStarted(agentName, decision.toolName());
            }
            String result = callback.call(arguments);
            memory.addSkillFeedback(result);
            recordToolResult(runId, agentName, decision.toolName(), result,
                    System.currentTimeMillis() - start, true, "");
        } catch (RuntimeException exception) {
            // 参数错误不能进入有来源的业务证据，也不能隐藏后让模型反复加载。
            String failure = applyFailure(memory, decision.toolName(), classifyFailure(exception, decision.toolName()));
            memory.addSkillFeedback("Skill 加载失败：" + failure + "；已加载的指导仍有效。");
            recordToolResult(runId, agentName, decision.toolName(), null,
                    System.currentTimeMillis() - start, false, failure);
        }
    }

    /** 最后一步仍无法形成回答时返回稳定结果，不再额外调用一次模型。 */
    private String budgetFallback(AgentWorkingMemory memory) {
        return "本次任务范围较大，已达到可执行步骤上限，部分内容未能核实。"
                + "以下结论仅基于已取得的 " + memory.evidenceCount() + " 条查询结果，供参考。"
                + "如需完整分析，请缩小时间范围或拆分问题后重试。";
    }

    /** 最后一步模型输出无法解析时返回真实失败原因，避免误报为预算耗尽。 */
    private String finalizationFailure(AgentWorkingMemory memory) {
        return "本次任务范围较大，未能完成完整分析。"
                + "已取得 " + memory.evidenceCount() + " 条查询结果；请缩小范围或拆分问题后重试。";
    }

    /** 只报告工具类型，不暴露参数、SQL和工具结果。 */
    @FunctionalInterface
    public interface ProgressListener {
        ProgressListener NOOP = (agentName, toolName) -> { };

        void onToolStarted(String agentName, String toolName);
    }

    private record PreparedToolCall(AgentDecision decision, ToolCallback callback, String arguments) {
    }

    private record SubmittedToolCall(PreparedToolCall call, FutureTask<ToolInvocationResult> task, long submittedAt) {
    }

    private record ToolInvocationResult(String content, RuntimeException exception, boolean timeout, long elapsedMillis) {
        private static ToolInvocationResult success(String content, long elapsedMillis) {
            return new ToolInvocationResult(content, null, false, elapsedMillis);
        }

        private static ToolInvocationResult failure(Exception exception, long elapsedMillis) {
            RuntimeException normalized = exception instanceof RuntimeException runtimeException
                    ? runtimeException : new IllegalStateException("工具执行失败", exception);
            return new ToolInvocationResult(null, normalized, false, elapsedMillis);
        }

        private static ToolInvocationResult timedOut() {
            return new ToolInvocationResult(null, null, true, 0);
        }
    }

    private record WorkerContext(Long userId, Long roleId, Long merchantId,
                                 Map<String, String> mdc, AiDiagnosticTrace.TraceContext traceContext,
                                 ExecutionBudget budget, ProgressListener progress) {
        private static WorkerContext capture(ExecutionBudget budget, ProgressListener progress) {
            return new WorkerContext(UserContext.getUserId(), UserContext.getRoleId(), UserContext.getMerchantId(),
                    MDC.getCopyOfContextMap(), AiDiagnosticTrace.captureContext(), budget, progress);
        }

        private void applyUser() {
            UserContext.setUserId(userId);
            UserContext.setRoleId(roleId);
            UserContext.setMerchantId(merchantId);
        }
    }

    /** 根任务及并行子 Agent 共享该预算；最后一次决策留给主 Agent 收尾。 */
    private static final class ExecutionBudget {
        private final String taskId = UUID.randomUUID().toString();
        private final AtomicInteger remaining;
        private final int decisionLimit;
        private final int maxToolCalls;
        private final AtomicInteger toolCalls = new AtomicInteger();
        private final long deadlineNanos;

        private ExecutionBudget(int limit, int maxToolCalls, int timeoutMillis) {
            this.remaining = new AtomicInteger(Math.max(limit, 0));
            this.decisionLimit = this.remaining.get();
            this.maxToolCalls = Math.max(maxToolCalls, 0);
            this.deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis);
        }

        /** 并行工具与主循环共用同一份任务时间。 */
        private long remainingMillis() {
            return Math.max(0, TimeUnit.NANOSECONDS.toMillis(deadlineNanos - System.nanoTime()));
        }

        private boolean tryConsumeDecision() {
            for (;;) {
                int left = remaining.get();
                if (left <= 0 || remainingMillis() <= 0) return false;
                if (remaining.compareAndSet(left, left - 1)) return true;
            }
        }

        private int remaining() {
            return remaining.get();
        }

        private boolean tryConsumeToolCall() {
            for (;;) {
                int used = toolCalls.get();
                if (used >= maxToolCalls || remainingMillis() <= 0) return false;
                if (toolCalls.compareAndSet(used, used + 1)) return true;
            }
        }

        /** 工具预算耗尽后直接进入收尾，不再允许模型提出无效调用。 */
        private boolean hasToolCalls() {
            return toolCalls.get() < maxToolCalls;
        }
    }

    private Map<String, ToolCallback> indexTools(ToolCallbackProvider provider) {
        Map<String, ToolCallback> indexed = new LinkedHashMap<>();
        Arrays.stream(provider.getToolCallbacks()).forEach(callback -> {
            String name = callback.getToolDefinition().name();
            if (indexed.putIfAbsent(name, callback) != null) {
                throw new IllegalStateException("Agent工具名称重复：" + name);
            }
        });
        return indexed;
    }

    private String writeArguments(AgentDecision decision) {
        try {
            return objectMapper.writeValueAsString(decision.toolArguments());
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("工具参数无法序列化", exception);
        }
    }

    /** 仅对无下游自动重试的业务只读查询额外尝试一次；重试也消耗工具预算。 */
    private String callReadWithRetry(ToolCallback callback, String arguments, String toolName,
                                     long remainingMillis, ExecutionBudget budget, String runId) {
        remainingMillis = Math.min(remainingMillis, budget.remainingMillis());
        long started = System.nanoTime();
        try {
            return callback.call(arguments);
        } catch (RuntimeException exception) {
            ToolFailure failure = classifyFailure(exception, toolName);
            long elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
            // Feign 连接/读超时为 1s/3s，至少预留一次完整调用及收尾；排队期限不足不重试。
            if (!PARALLEL_READ_ONLY_TOOLS.contains(toolName) || !failure.transientFailure()
                    || Thread.currentThread().isInterrupted() || remainingMillis - elapsed < 4000
                    || !budget.tryConsumeToolCall()) throw exception;
            AiDiagnosticTrace.event("agent.tool.retry", Map.of("runId", runId, "tool", toolName,
                    "attempt", 2, "type", failure.type(), "remainingMillis", remainingMillis - elapsed));
            return callback.call(arguments);
        }
    }

    /** 主线程统一更新不可用状态和参数错误次数，工作线程不改证据或工作记忆。 */
    private String applyFailure(AgentWorkingMemory memory, String toolName, ToolFailure failure) {
        String next;
        boolean correctable = failure.type().equals("PARAMETER");
        if (correctable) {
            next = memory.recordParameterError(toolName, failure.reason()) < 2
                    ? "对照参数 Schema 和具体错误有依据地修正；不要重复原请求或猜参数，缺信息则询问用户"
                    : "相同参数错误再次出现，停止猜测，询问用户补充信息";
            if (next.startsWith("相同")) memory.stopTool(toolName, next);
        } else if (failure.type().equals("NOT_FOUND")) {
            next = "正常未找到结果；不自动扩大范围或调查原因";
        } else {
            next = failure.type().equals("PERMISSION") ? "停止该操作，不重试、不换工具绕过权限"
                    : failure.type().equals("WRITE_UNCERTAIN") ? "先核实执行状态；未确认可靠幂等及原请求参数前禁止重复写入"
                    : "Java重试已结束或不适用；本任务停止该工具，不修改参数重试，使用已有证据或说明未能核实";
            memory.stopTool(toolName, next);
            // 只有已知同一业务依赖故障才联动停用，不将未知错误扩大为全站故障。
            if (failure.type().equals("SERVICE")) {
                Set<String> group = toolName.equals("query_inventory") || toolName.equals("query_inventory_alerts")
                        ? Set.of("query_inventory", "query_inventory_alerts")
                        : toolName.equals("query_purchase_orders") || toolName.equals("query_purchase_order_detail")
                        ? Set.of("query_purchase_orders", "query_purchase_order_detail") : Set.of(toolName);
                group.forEach(name -> memory.stopTool(name, next));
            }
        }
        String feedback = "类型=" + failure.type() + "；原因=" + failure.reason()
                + "；可重试=" + (correctable && !memory.isToolStopped(toolName) ? "仅允许修正参数" : "否") + "；下一步=" + next;
        AiDiagnosticTrace.event("agent.tool.failurePolicy", Map.of("tool", toolName, "type", failure.type(),
                "feedback", feedback));
        return feedback;
    }

    /** 依赖异常按状态和原因分类；未知系统错误不被误当成参数错误或零记录。 */
    private ToolFailure classifyFailure(RuntimeException exception, String toolName) {
        for (Throwable current = exception; current != null; current = current.getCause()) {
            Integer status = current instanceof BusinessException business ? business.getCode()
                    : current instanceof feign.FeignException feign ? feign.status() : null;
            if (status != null) {
                if (status == 401 || status == 403) return new ToolFailure("PERMISSION", "当前身份无权执行该操作", false);
                if (status == 404) return new ToolFailure("NOT_FOUND", "未找到请求的记录", false);
                if (status == 400) return new ToolFailure("PARAMETER", safeParameterReason(current), false);
                if (status == 429 || status == 502 || status == 503 || status == 504 || status == -1)
                    return transportFailure(toolName, "依赖暂时不可用、超时或限流");
            }
            if (current instanceof java.net.SocketTimeoutException || current instanceof java.net.SocketException
                    || current instanceof java.net.http.HttpTimeoutException || current instanceof java.util.concurrent.TimeoutException)
                return transportFailure(toolName, "网络连接或查询超时");
            if (current instanceof IllegalArgumentException)
                return new ToolFailure("PARAMETER", safeParameterReason(current), false);
        }
        String sqlReason = readableToolError(exception, toolName);
        if (sqlReason.startsWith("SQL")) return new ToolFailure("PARAMETER", sqlReason, false);
        if (sqlReason.startsWith("数据库访问")) return new ToolFailure("PERMISSION", sqlReason, false);
        return new ToolFailure("SYSTEM", "工具执行失败，未分类系统错误；未取得可信结果", false);
    }

    /** 写操作的网络故障不能推断没有提交，默认禁止自动重放。 */
    private ToolFailure transportFailure(String toolName, String reason) {
        boolean readOnly = PARALLEL_READ_ONLY_TOOLS.contains(toolName) || toolName.equals("search_knowledge")
                || toolName.startsWith("execute_sql_");
        return new ToolFailure(readOnly ? "SERVICE" : "WRITE_UNCERTAIN", reason, readOnly);
    }

    /** 只回传短参数校验信息，过滤凭据及地址，不回传底层堆栈。 */
    private String safeParameterReason(Throwable exception) {
        if (exception instanceof feign.FeignException) return "请求参数不合法，请对照工具 Schema 修正";
        String message = exception.getMessage();
        if (message == null) return "参数不符合工具 Schema";
        String safe = message.replaceAll("(?i)(password|token|secret|authorization|api[-_]?key)\\s*[:=]\\s*[^\\s,;]+", "$1=***")
                .replaceAll("https?://[^\\s]+", "[地址已隐藏]").replace('\n', ' ');
        return safe.substring(0, Math.min(safe.length(), 180));
    }

    private record ToolFailure(String type, String reason, boolean transientFailure) { }

    /** 仅将只读 SQL 的已知错误分类反馈给模型，绝不透传外部异常原文或连接凭证。 */
    private String readableToolError(RuntimeException exception, String toolName) {
        Throwable current = exception;
        for (int depth = 0; current != null && depth < 8; depth++) {
            if (current instanceof BusinessException businessException
                    && businessException.getMessage() != null
                    && !businessException.getMessage().isBlank()) {
                return businessException.getMessage();
            }
            if (toolName != null && toolName.startsWith("execute_sql_")) {
                String message = current.getMessage();
                String normalized = message == null ? "" : message.toLowerCase(java.util.Locale.ROOT);
                if (normalized.contains("unknown column")) {
                    return "SQL 查询引用了不存在的字段。请对照已知表结构修正列或同库关联；无法确定时查询结构，不要仅修改筛选条件重试。";
                }
                if (normalized.contains("doesn't exist") || normalized.contains("unknown table")) {
                    return "SQL 查询引用了不存在的表。请核对当前数据库及表结构，不要放宽业务范围重试。";
                }
                if (normalized.contains("sql syntax")) {
                    return "SQL 语法错误。请检查语法后修正，不要将失败当作零记录。";
                }
                if (normalized.contains("access denied") || normalized.contains("command denied")) {
                    return "数据库访问被拒绝，本次未取得数据。不能通过修改业务筛选条件解决权限问题。";
                }
            }
            current = current.getCause();
        }
        return "工具执行失败，未分类系统错误；不要修改参数重试";
    }

    /** 记录结构化动作，避免把 AgentDecision record 直接交给诊断序列化。 */
    private void recordDecision(String runId, String agentName, int step, AgentDecision decision,
                                boolean toolsAllowed, int remainingDecisions) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("runId", runId);
        fields.put("agent", agentName);
        fields.put("step", step);
        fields.put("action", decision.action().name());
        fields.put("purpose", decision.purpose() == null ? "" : decision.purpose());
        fields.put("tool", decision.toolName() == null ? "" : decision.toolName());
        fields.put("toolsAllowed", toolsAllowed);
        fields.put("remainingDecisions", remainingDecisions);
        AiDiagnosticTrace.event("agent.decision.parsed", fields);
    }

    /** 记录工具调用请求；知识工具参数可用于排查检索，其余工具仅保留名称和参数长度。 */
    private void recordToolRequest(String runId, String agentName, AgentDecision decision, String arguments) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("runId", runId);
        fields.put("agent", agentName);
        fields.put("tool", decision.toolName());
        fields.put("purpose", decision.purpose() == null ? "" : decision.purpose());
        fields.put("argumentsCharacters", arguments.length());
        if (isKnowledgeTool(decision.toolName())) {
            fields.put("arguments", arguments);
        }
        AiDiagnosticTrace.event("agent.tool.request", fields);
    }

    /** 工具被 Java 侧阻止时显式记录，以区分模型没有调用和调用被拒绝。 */
    private void recordToolSkipped(String runId, String agentName, String toolName, String reason) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("runId", runId);
        fields.put("agent", agentName);
        fields.put("tool", toolName == null ? "" : toolName);
        fields.put("reason", reason);
        AiDiagnosticTrace.event("agent.tool.skipped", fields);
        if (AgentTranscript.enabled()) {
            AgentTranscript.record("skipped", Map.of(
                    "tool", toolName == null ? "" : toolName,
                    "reason", reason));
        }
    }

    /** 知识检索保留正文帮助排查证据，业务工具避免把真实业务明细写入诊断。 */
    private void recordToolResult(String runId, String agentName, String toolName, String result,
                                  long elapsedMillis, boolean success, String failureMessage) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("runId", runId);
        fields.put("agent", agentName);
        fields.put("tool", toolName == null ? "" : toolName);
        fields.put("success", success);
        fields.put("elapsedMillis", elapsedMillis);
        fields.put("resultCharacters", result == null ? 0 : result.length());
        if (isKnowledgeTool(toolName) && result != null) {
            fields.put("result", result);
        }
        if (!success) {
            fields.put("failure", failureMessage == null ? "" : failureMessage);
        }
        AiDiagnosticTrace.event("agent.tool.result", fields);
    }

    private boolean isKnowledgeTool(String toolName) {
        return "search_knowledge".equals(toolName);
    }

    /** 记录 Java 侧兜底，避免分析时把非模型回答误判成模型 FINISH。 */
    private void recordRunFallback(String runId, String agentName, String reason, AgentWorkingMemory memory) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("runId", runId);
        fields.put("agent", agentName);
        fields.put("outcome", "FALLBACK");
        fields.put("reason", reason);
        fields.put("evidenceCount", memory.evidenceCount());
        AiDiagnosticTrace.event("agent.run.completed", fields);
    }
}
