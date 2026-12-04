package com.inventory.ai.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.inventory.ai.skill.AgentSkillRegistry;
import com.inventory.ai.skill.AgentSkillTool;
import com.inventory.ai.diagnostics.AiDiagnosticTrace;
import com.inventory.common.UserContext;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

import static com.inventory.ai.agent.AgentLoopExecutorTest.beginNativeRound;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Agent 优化的低成本回归测试。
 *
 * <p>这里不连接模型、数据库或外部服务，只用固定工具延迟验证批量决策是否减少模型往返，
 * 并验证有依赖的查询仍按阶段执行。测试不对毫秒数做精确断言，避免把机器负载误当成性能结论。</p>
 */
class AgentOptimizationTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private final AgentLoopProperties properties = new AgentLoopProperties();
    private final AgentDecisionService decisions = mock(AgentDecisionService.class);
    private final ChatClient client = mock(ChatClient.class);

    /** 批量不能绕过工具总预算，工作线程使用并恢复请求身份与诊断上下文。 */
    @Test
    void rejectedSubmissionDoesNotMislabelOtherResult() throws Exception {
        ToolCallback inventory = tool("query_inventory_snapshot", "不应执行的库存结果");
        ToolCallback purchase = tool("query_purchase_orders", "采购成功结果");
        AtomicInteger step = new AtomicInteger();
        when(decisions.decide(eq(client), any(), any(), anyString(), eq("main"),
                anyInt(), anyInt(), anyBoolean())).thenAnswer(invocation -> {
            AgentWorkingMemory memory = invocation.getArgument(1);
            if (step.getAndIncrement() == 0) {
                return beginNativeRound(memory, batch(callItem("库存", "query_inventory_snapshot", "{}"),
                        callItem("采购", "query_purchase_orders", "{}")));
            }
            assertTrue(nativeContextContains(memory, "采购成功结果"));
            assertTrue(nativeContextContains(memory, "失败"));
            return finish("采购结果有效");
        });
        var executor = Executors.newFixedThreadPool(2);
        AtomicInteger submissions = new AtomicInteger();
        try {
            java.util.concurrent.Executor rejectingFirst = task -> {
                if (submissions.getAndIncrement() == 0) throw new RejectedExecutionException();
                executor.execute(task);
            };
            assertEquals("采购结果有效", new AgentLoopExecutor(decisions, mapper, properties,
                    new AgentSkillRegistry(), rejectingFirst).runDetailed("main", client,
                    ToolCallbackProvider.from(inventory, purchase), "库存与采购", null, 3, null, null));
        } finally {
            executor.shutdownNow();
        }
    }

    /** 新协议的单项加载可生效，而下一请求不能继承已加载工作流。 */
    @Test
    void independentBatchUsesOneDecisionAndRunsToolsConcurrently() throws Exception {
        AtomicInteger active = new AtomicInteger();
        AtomicInteger maxActive = new AtomicInteger();
        CountDownLatch bothStarted = new CountDownLatch(2);
        ToolCallback inventory = delayedTool("query_inventory_snapshot", "库存证据", active, maxActive, bothStarted);
        ToolCallback purchase = delayedTool("query_purchase_orders", "采购证据", active, maxActive, bothStarted);
        ToolCallbackProvider provider = ToolCallbackProvider.from(inventory, purchase);
        AtomicInteger decisionCount = new AtomicInteger();

        when(decisions.decide(eq(client), any(), any(ToolCallbackProvider.class), anyString(), eq("main"),
                anyInt(), anyInt(), anyBoolean())).thenAnswer(invocation -> {
            AgentWorkingMemory memory = invocation.getArgument(1);
            if (decisionCount.getAndIncrement() == 0) {
                return beginNativeRound(memory, batch(
                        callItem("查库存", "query_inventory_snapshot", "{\"sku\":\"A\"}"),
                        callItem("查采购", "query_purchase_orders", "{\"sku\":\"A\"}")));
            }
            assertTrue(nativeContextContains(memory, "库存证据"));
            assertTrue(nativeContextContains(memory, "采购证据"));
            return finish("已汇总库存和采购证据");
        });

        ExecutorService executor = Executors.newFixedThreadPool(3);
        try {
            AgentLoopExecutor loop = new AgentLoopExecutor(decisions, mapper, properties,
                    new AgentSkillRegistry(), executor);
            assertEquals("已汇总库存和采购证据", loop.runDetailed("main", client, provider,
                    "同时查库存和采购", null, 3, null, null));

            assertEquals(2, decisionCount.get(), "独立工具应合并到一次模型决策");
            assertTrue(bothStarted.await(1, java.util.concurrent.TimeUnit.SECONDS),
                    "两个独立工具都应被提交执行");
            assertTrue(maxActive.get() >= 2,
                    "批量只读工具应允许并行，且不应退化为顺序调用");
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void dependentListAndDetailRemainTwoToolStages() throws Exception {
        ToolCallback list = tool("query_purchase_orders", "订单 PO-1");
        ToolCallback detail = tool("query_purchase_order_detail", "订单明细 2 行");
        ToolCallbackProvider provider = ToolCallbackProvider.from(list, detail);
        AtomicInteger decisionCount = new AtomicInteger();
        when(decisions.decide(eq(client), any(), any(ToolCallbackProvider.class), anyString(), eq("main"),
                anyInt(), anyInt(), anyBoolean())).thenAnswer(invocation -> {
            AgentWorkingMemory memory = invocation.getArgument(1);
            int step = decisionCount.getAndIncrement();
            if (step == 0) {
                return beginNativeRound(memory, call("query_purchase_orders", "{\"status\":\"待审核\"}"));
            }
            if (step == 1) {
                assertTrue(nativeContextContains(memory, "订单 PO-1"));
                return beginNativeRound(memory, call("query_purchase_order_detail", "{\"orderNo\":\"PO-1\"}"));
            }
            assertTrue(nativeContextContains(memory, "订单明细 2 行"));
            return finish("订单 PO-1 共 2 行明细");
        });

        AgentLoopExecutor loop = new AgentLoopExecutor(decisions, mapper, properties,
                new AgentSkillRegistry());
        assertEquals("订单 PO-1 共 2 行明细", loop.runDetailed("main", client, provider,
                "先找订单再看明细", null, 4, null, null));
        assertEquals(3, decisionCount.get(), "依赖结果必须经过下一轮模型决策");
    }

    private ToolCallback delayedTool(String name, String response, AtomicInteger active,
                                     AtomicInteger maxActive, CountDownLatch bothStarted) {
        ToolCallback callback = mock(ToolCallback.class);
        ToolDefinition definition = mock(ToolDefinition.class);
        when(definition.name()).thenReturn(name);
        when(callback.getToolDefinition()).thenReturn(definition);
        when(callback.call(anyString())).thenAnswer(invocation -> {
            int now = active.incrementAndGet();
            maxActive.accumulateAndGet(now, Math::max);
            bothStarted.countDown();
            try {
                bothStarted.await(1, java.util.concurrent.TimeUnit.SECONDS);
                Thread.sleep(20);
                return response;
            } finally {
                active.decrementAndGet();
            }
        });
        return callback;
    }

    private ToolCallback tool(String name, String response) {
        ToolCallback callback = mock(ToolCallback.class);
        ToolDefinition definition = mock(ToolDefinition.class);
        when(definition.name()).thenReturn(name);
        when(callback.getToolDefinition()).thenReturn(definition);
        when(callback.call(anyString())).thenReturn(response);
        return callback;
    }

    private AgentDecision.ToolCall callItem(String purpose, String toolName, String arguments) {
        try {
            return new AgentDecision.ToolCall(purpose, toolName, mapper.readTree(arguments));
        } catch (Exception exception) {
            throw new IllegalArgumentException(exception);
        }
    }

    private AgentDecision batch(AgentDecision.ToolCall... calls) {
        return new AgentDecision(AgentAction.CALL_TOOLS, "并行读取独立数据", null, null,
                null, List.of(calls), true);
    }

    private AgentDecision call(String name, String arguments) {
        try {
            return new AgentDecision(AgentAction.CALL_TOOL, "查询", name,
                    mapper.readTree(arguments), null, null, false);
        } catch (Exception exception) {
            throw new IllegalArgumentException(exception);
        }
    }

    private AgentDecision finish(String answer) {
        return new AgentDecision(AgentAction.FINISH, "收尾", null, null, answer, null, false);
    }

    /** 模型实际看到的工具结果只在 nativeMessages。 */
    private static boolean nativeContextContains(AgentWorkingMemory memory, String text) {
        return memory.nativeMessages().stream()
                .filter(org.springframework.ai.chat.messages.ToolResponseMessage.class::isInstance)
                .map(org.springframework.ai.chat.messages.ToolResponseMessage.class::cast)
                .flatMap(message -> message.getResponses().stream())
                .anyMatch(response -> response.responseData() != null
                        && response.responseData().contains(text));
    }
}
