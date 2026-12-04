package com.inventory.ai.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.inventory.ai.diagnostics.AiDiagnosticTrace;
import com.inventory.ai.skill.AgentSkillRegistry;
import com.inventory.common.exception.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.definition.ToolDefinition;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import java.net.ConnectException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AgentLoopExecutorTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private final AgentLoopProperties properties = new AgentLoopProperties();
    private final AgentDecisionService decisions = mock(AgentDecisionService.class);
    private final ChatClient client = mock(ChatClient.class);
    private final AgentSkillRegistry skillRegistry = mock(AgentSkillRegistry.class);
    private final AgentLoopExecutor loop = new AgentLoopExecutor(decisions, mapper, properties, skillRegistry);

    @BeforeEach
    void keepMockRegistryToolsMounted() {
        when(skillRegistry.initialToolNames(any())).thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void shouldStreamFinalDecisionWithoutSecondModelCall() {
        ToolCallbackProvider provider = ToolCallbackProvider.from();
        when(decisions.decideStreaming(eq(client), any(), eq(provider), anyString(),
                eq("main"), anyInt(), anyInt(), anyBoolean(), any()))
                .thenAnswer(invocation -> {
                    Consumer<String> listener = invocation.getArgument(8);
                    listener.accept("第一段");
                    listener.accept("第二段");
                    return finish("第一段第二段");
                });
        List<String> deltas = new ArrayList<>();

        String result = loop.runDetailed("main", client, provider,
                "回答问题", null, 3, AgentLoopExecutor.ProgressListener.NOOP, deltas::add);

        assertEquals("第一段第二段", result);
        assertEquals(List.of("第一段", "第二段"), deltas);
        verify(decisions, times(1)).decideStreaming(eq(client), any(), eq(provider),
                anyString(), eq("main"), anyInt(), anyInt(), anyBoolean(), any());
        verify(decisions, never()).decide(eq(client), any(), eq(provider), anyString(),
                eq("main"), anyInt(), anyInt(), anyBoolean());
    }

    @Test
    void shouldNotAppendFallbackAfterPartialStreamFailure() {
        ToolCallbackProvider provider = ToolCallbackProvider.from();
        when(decisions.decideStreaming(eq(client), any(), eq(provider), anyString(),
                eq("main"), anyInt(), anyInt(), anyBoolean(), any()))
                .thenAnswer(invocation -> {
                    Consumer<String> listener = invocation.getArgument(8);
                    listener.accept("部分回答");
                    throw new IllegalStateException("模型流中断");
                });
        List<String> deltas = new ArrayList<>();

        assertThrows(IllegalStateException.class, () -> loop.runDetailed("main", client,
                provider, "回答问题", null, 1,
                AgentLoopExecutor.ProgressListener.NOOP, deltas::add));
        assertEquals(List.of("部分回答"), deltas);
    }

    @Test
    void shouldObserveToolResultBeforeNextDecisionAndFinish() throws Exception {
        ToolCallback tool = tool("query_inventory_snapshot", "库存 3 件");
        ToolCallbackProvider provider = ToolCallbackProvider.from(tool);
        AtomicInteger decisionsMade = new AtomicInteger();
        when(decisions.decide(eq(client), any(), any(ToolCallbackProvider.class), anyString(), eq("main"),
                anyInt(), anyInt(), anyBoolean()))
                .thenAnswer(invocation -> {
                    AgentWorkingMemory memory = invocation.getArgument(1);
                    if (decisionsMade.incrementAndGet() == 1) {
                        assertFalse(nativeContextContains(memory, "库存 3 件"));
                        return beginNativeRound(memory, call("query_inventory_snapshot", "{\"keyword\":\"商品A\"}"));
                    }
                    assertTrue(nativeContextContains(memory, "成功 [E1]"));
                    assertTrue(nativeContextContains(memory, "库存 3 件"));
                    return finish("商品A可用库存为 3 件（证据 E1）。");
                });

        String answer = loop.runDetailed("main", client, provider, "查询商品A库存", null, 3, null, null);

        assertEquals("商品A可用库存为 3 件（证据 E1）。", answer);
        verify(tool).call("{\"keyword\":\"商品A\"}");
    }

    @Test
    void shouldNotifyProgressBeforeToolExecution() throws Exception {
        ToolCallback tool = tool("query_inventory_snapshot", "库存 3 件");
        ToolCallbackProvider provider = ToolCallbackProvider.from(tool);
        when(decisions.decide(eq(client), any(), eq(provider), anyString(), eq("main"),
                anyInt(), anyInt(), anyBoolean()))
                .thenReturn(call("query_inventory_snapshot", "{\"keyword\":\"商品A\"}"),
                        finish("已完成"));
        List<String> events = new ArrayList<>();

        assertEquals("已完成", loop.runDetailed("main", client, provider, "查库存", null, 3,
                (agent, toolName) -> events.add(agent + ":" + toolName), null));

        assertEquals(List.of("main:query_inventory_snapshot"), events);
    }

    @Test
    void shouldNotRepeatIdenticalToolCall() throws Exception {
        ToolCallback tool = tool("query_inventory_snapshot", "库存 3 件");
        ToolCallbackProvider provider = ToolCallbackProvider.from(tool);
        when(decisions.decide(eq(client), any(), eq(provider), anyString(), eq("main"),
                anyInt(), anyInt(), anyBoolean()))
                .thenReturn(
                        call("query_inventory_snapshot", "{\"keyword\":\"商品A\"}"),
                        call("query_inventory_snapshot", "{\"keyword\":\"商品A\"}"),
                        finish("已确认库存。")
                );

        assertEquals("已确认库存。", loop.runDetailed("main", client, provider, "查库存", null, 3, null, null));
        verify(tool, times(1)).call("{\"keyword\":\"商品A\"}");
    }

    @Test
    void shouldKeepFastBatchResultWhenAnotherCallTimesOut() throws Exception {
        properties.setParallelToolTimeoutMillis(100);
        ToolCallback slow = tool("query_inventory_snapshot", "慢结果");
        when(slow.call(anyString())).thenAnswer(invocation -> {
            try {
                Thread.sleep(300);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("已取消", exception);
            }
            return "慢结果";
        });
        ToolCallback fast = tool("query_low_stock_alerts", "快速结果");
        ToolCallbackProvider provider = ToolCallbackProvider.from(slow, fast);
        AgentLoopExecutor parallelLoop = new AgentLoopExecutor(decisions, mapper, properties, skillRegistry,
                command -> new Thread(command, "batch-test").start());
        when(decisions.decide(eq(client), any(), any(ToolCallbackProvider.class), anyString(), eq("main"),
                anyInt(), anyInt(), anyBoolean()))
                .thenAnswer(invocation -> beginNativeRound(invocation.getArgument(1),
                        batch("query_inventory_snapshot", "query_low_stock_alerts")))
                .thenAnswer(invocation -> {
                    AgentWorkingMemory memory = invocation.getArgument(1);
                    assertTrue(nativeContextContains(memory, "工具执行超时"));
                    assertTrue(nativeContextContains(memory, "快速结果"));
                    return finish("已汇总");
                });

        assertEquals("已汇总", parallelLoop.runDetailed("main", client, provider, "查库存", null, 2, null, null));
        verify(fast).call(anyString());
    }

    @Test
    void shouldAskUserWithoutCallingAnyTool() {
        ToolCallbackProvider provider = ToolCallbackProvider.from();
        when(decisions.decide(eq(client), any(), eq(provider), anyString(), eq("main"),
                anyInt(), anyInt(), anyBoolean()))
                .thenReturn(new AgentDecision(
                        AgentAction.ASK_USER,
                        "缺少要调查的 SKU",
                        null,
                        null,
                        "请告诉我需要调查的 SKU 编码。",
                        null,
                        false
                ));

        assertEquals(
                "请告诉我需要调查的 SKU 编码。",
                loop.runDetailed("main", client, provider, "调查这个商品", null, 3, null, null)
        );
    }

    @Test
    void shouldReserveLastStepForFinalAnswerWithoutExceedingLimit() throws Exception {
        ToolCallback tool = tool("query_inventory_snapshot", "库存 3 件");
        ToolCallbackProvider provider = ToolCallbackProvider.from(tool);
        when(decisions.decide(eq(client), any(), eq(provider), anyString(), eq("main"),
                eq(1), eq(2), eq(true)))
                .thenReturn(call("query_inventory_snapshot", "{\"keyword\":\"商品A\"}"));
        when(decisions.decide(eq(client), any(), eq(provider), anyString(), eq("main"),
                eq(2), eq(2), eq(false)))
                .thenReturn(finish("商品A库存为 3 件。"));

        assertEquals("商品A库存为 3 件。",
                loop.runDetailed("main", client, provider, "查询商品A库存", null, 2, null, null));

        verify(decisions, times(2)).decide(eq(client), any(), eq(provider), anyString(), eq("main"),
                anyInt(), eq(2), anyBoolean());
        verify(tool).call(any(String.class));
    }

    @Test
    void shouldReportFinalizationFailureInsteadOfBudgetExhaustion() {
        ToolCallbackProvider provider = ToolCallbackProvider.from();
        when(decisions.decide(eq(client), any(), eq(provider), anyString(), eq("main"),
                eq(1), eq(1), eq(false)))
                .thenThrow(new IllegalArgumentException("不是合法 JSON"));

        assertEquals("暂时无法生成完整答复，请稍后重试。",
                loop.runDetailed("main", client, provider, "形成最终建议", null, 1, null, null));
    }

    @Test
    void shouldTraceToolRejectionResultMemoryAndRunCompletion() throws Exception {
        ToolCallback tool = tool("query_inventory_snapshot", "库存 3 件");
        ToolCallbackProvider provider = ToolCallbackProvider.from(tool);
        when(decisions.decide(eq(client), any(), eq(provider), anyString(), eq("main"),
                anyInt(), anyInt(), anyBoolean()))
                .thenAnswer(invocation -> beginNativeRound(invocation.getArgument(1),
                        call("query_inventory_snapshot", "{\"keyword\":\"商品A\"}")))
                .thenAnswer(invocation -> beginNativeRound(invocation.getArgument(1),
                        call("query_inventory_snapshot", "{\"keyword\":\"商品A\"}")))
                .thenReturn(finish("已确认库存。"));

        try (AiDiagnosticTrace.Session session = AiDiagnosticTrace.open("loop-test")) {
            assertEquals("已确认库存。", loop.runDetailed("main", client, provider, "查库存", null, 3, null, null));

            List<AiDiagnosticTrace.Event> events = session.snapshot().events();
            assertTrue(events.stream().anyMatch(event -> event.type().equals("agent.tool.result")
                    && Boolean.TRUE.equals(event.fields().get("success"))));
            assertTrue(events.stream().anyMatch(event -> event.type().equals("agent.tool.skipped")
                    && "完全相同的工具调用已执行过".equals(event.fields().get("reason"))));
            assertTrue(events.stream().anyMatch(event -> event.type().equals("agent.memory.evidence")
                    && "E2".equals(event.fields().get("evidenceId"))));
            assertTrue(events.stream().filter(event -> event.type().equals("agent.native.toolResponses")).count() == 2);
            assertTrue(events.stream().anyMatch(event -> event.type().equals("agent.run.completed")
                    && "FINISH".equals(event.fields().get("outcome"))));
        }
    }

    private AgentDecision call(String name, String arguments) throws Exception {
        return new AgentDecision(
                AgentAction.CALL_TOOL,
                "核实数据",
                name,
                mapper.readTree(arguments),
                null,
                null,
                false,
                null
        );
    }

    private AgentDecision finish(String answer) {
        return new AgentDecision(AgentAction.FINISH, "已有足够证据", null, null, answer, null, false);
    }

    private AgentDecision batch(String first, String second) {
        return new AgentDecision(AgentAction.CALL_TOOLS, null, null, null, null,
                List.of(new AgentDecision.ToolCall("查询一", first, mapper.createObjectNode()),
                        new AgentDecision.ToolCall("查询二", second, mapper.createObjectNode())), true);
    }

    /** 外部错误只允许分类反馈，修复依据可见但原始异常中的敏感信息不可见。 */
    @Test
    void shouldExposeSqlFailureCategoryWithoutLeakingRawException() throws Exception {
        String[] errors = {"Unknown column 'unit' in 'field list'", "Table doesn't exist",
                "You have an error in your SQL syntax", "Access denied for user", "connection refused"};
        String[] categories = {"不存在的字段", "不存在的表", "SQL 语法错误", "数据库访问被拒绝", "工具执行失败"};
        for (int index = 0; index < errors.length; index++) {
            ToolCallback callback = tool("execute_sql_catalog_db", "unused");
            when(callback.call(anyString())).thenThrow(new IllegalStateException("外部包装",
                    new IllegalStateException(errors[index] + " password=private-secret host=private-host")));
            ToolCallbackProvider provider = ToolCallbackProvider.from(callback);
            String expected = categories[index];
            AtomicInteger count = new AtomicInteger();
            when(decisions.decide(eq(client), any(), any(ToolCallbackProvider.class), anyString(), eq("main"),
                    anyInt(), anyInt(), anyBoolean())).thenAnswer(invocation -> {
                        if (count.incrementAndGet() == 1) {
                            return beginNativeRound(invocation.getArgument(1),
                                    call("execute_sql_catalog_db", "{\"sql\":\"SELECT id FROM product_sku LIMIT 1\"}"));
                        }
                        AgentWorkingMemory memory = invocation.getArgument(1);
                        assertTrue(nativeContextContains(memory, expected));
                        assertTrue(nativeContextContains(memory, "失败"));
                        assertFalse(nativeContextContains(memory, "private-secret"));
                        assertFalse(nativeContextContains(memory, "private-host"));
                        return finish("查询失败");
                    });
            assertEquals("查询失败", loop.runDetailed("main", client, provider, "查商品", null, 2, null, null));
        }
    }

    @Test
    void shouldRetryReadOnly503OnceAndUseSuccessfulResult() throws Exception {
        ToolCallback tool = tool("query_inventory_snapshot", "库存 3 件");
        AtomicInteger calls = new AtomicInteger();
        when(tool.call(anyString())).thenAnswer(invocation -> {
            if (calls.incrementAndGet() == 1) throw new BusinessException(503, "服务暂时不可用");
            return "库存 3 件";
        });
        ToolCallbackProvider provider = ToolCallbackProvider.from(tool);
        when(decisions.decide(eq(client), any(), any(ToolCallbackProvider.class), anyString(), eq("main"),
                anyInt(), anyInt(), anyBoolean()))
                .thenReturn(call("query_inventory_snapshot", "{\"keyword\":\"商品A\"}"))
                .thenReturn(finish("商品A可用库存为3件。"));

        assertEquals("商品A可用库存为3件。", loop.runDetailed("main", client, provider,
                "查询商品A库存", null, 3, null, null));
        assertEquals(2, calls.get());
    }

    @Test
    void shouldStopInventoryToolGroupAfterReadOnlyFailureExhausted() throws Exception {
        ToolCallback inventory = tool("query_inventory_snapshot", "不应成功");
        ToolCallback alerts = tool("query_low_stock_alerts", "不应调用");
        when(inventory.call(anyString())).thenThrow(new BusinessException(503, "服务暂时不可用"));
        ToolCallbackProvider provider = ToolCallbackProvider.from(inventory, alerts);
        AtomicInteger step = new AtomicInteger();
        when(decisions.decide(eq(client), any(), any(ToolCallbackProvider.class), anyString(),
                eq("main"), anyInt(), anyInt(), anyBoolean())).thenAnswer(invocation -> {
            return switch (step.getAndIncrement()) {
                case 0 -> call("query_inventory_snapshot", "{\"keyword\":\"商品A\"}");
                case 1 -> call("query_low_stock_alerts", "{\"keyword\":\"商品A\"}");
                default -> finish("当前库存暂时无法核实。");
            };
        });

        assertEquals("当前库存暂时无法核实。", loop.runDetailed("main", client, provider,
                "查询商品A库存", null, 4, null, null));
        verify(inventory, times(2)).call(anyString());
        verify(alerts, never()).call(anyString());
    }

    @Test
    void shouldAllowEvidenceBasedParameterCorrectionButStopRepeatedSameError() throws Exception {
        ToolCallback tool = tool("query_inventory_snapshot", "库存 3 件");
        AtomicInteger calls = new AtomicInteger();
        when(tool.call(anyString())).thenAnswer(invocation -> {
            calls.incrementAndGet();
            String arguments = invocation.getArgument(0);
            if (arguments.contains("bad")) throw new BusinessException(400, "缺少有效 SKU");
            return "库存 3 件";
        });
        ToolCallbackProvider provider = ToolCallbackProvider.from(tool);
        when(decisions.decide(eq(client), any(), any(ToolCallbackProvider.class), anyString(), eq("main"),
                anyInt(), anyInt(), anyBoolean()))
                .thenReturn(call("query_inventory_snapshot", "{\"keyword\":\"bad\"}"))
                .thenReturn(call("query_inventory_snapshot", "{\"keyword\":\"bad\"}"))
                .thenReturn(call("query_inventory_snapshot", "{\"keyword\":\"bad2\"}"))
                .thenReturn(finish("参数仍不完整，请提供有效 SKU。"));

        assertEquals("参数仍不完整，请提供有效 SKU。", loop.runDetailed("main", client, provider,
                "查询库存", null, 5, null, null));
        assertEquals(2, calls.get());
    }

    @Test
    void shouldNotRetryPermissionFailureOrExposeRawDetails() throws Exception {
        ToolCallback tool = tool("query_inventory_snapshot", "不应成功");
        when(tool.call(anyString())).thenThrow(new BusinessException(403,
                "permission=private-secret host=private-host"));
        ToolCallbackProvider provider = ToolCallbackProvider.from(tool);
        AtomicInteger step = new AtomicInteger();
        when(decisions.decide(eq(client), any(), any(ToolCallbackProvider.class), anyString(), eq("main"),
                anyInt(), anyInt(), anyBoolean())).thenAnswer(invocation -> {
            if (step.getAndIncrement() == 0) {
                return beginNativeRound(invocation.getArgument(1),
                        call("query_inventory_snapshot", "{\"keyword\":\"商品A\"}"));
            }
            AgentWorkingMemory memory = invocation.getArgument(1);
            assertFalse(nativeContextContains(memory, "private-secret"));
            assertFalse(nativeContextContains(memory, "private-host"));
            assertTrue(nativeContextContains(memory, "停止该操作"));
            return finish("当前身份无权查询该库存。");
        });

        assertEquals("当前身份无权查询该库存。", loop.runDetailed("main", client, provider,
                "查询库存", null, 3, null, null));
        verify(tool, times(1)).call(anyString());
    }

    @Test
    void shouldTreatEmptyReadResultAsNormalAndKeepToolAvailable() throws Exception {
        ToolCallback tool = tool("query_inventory_snapshot", "[]");
        ToolCallbackProvider provider = ToolCallbackProvider.from(tool);
        when(decisions.decide(eq(client), any(), any(ToolCallbackProvider.class), anyString(), eq("main"),
                anyInt(), anyInt(), anyBoolean()))
                .thenReturn(call("query_inventory_snapshot", "{\"keyword\":\"商品A\"}"))
                .thenReturn(call("query_inventory_snapshot", "{\"keyword\":\"商品B\"}"))
                .thenReturn(finish("未找到对应库存记录。"));

        assertEquals("未找到对应库存记录。", loop.runDetailed("main", client, provider,
                "查询库存", null, 4, null, null));
        verify(tool, times(2)).call(anyString());
    }

    @Test
    void shouldNotRetryUncertainWriteFailure() throws Exception {
        ToolCallback tool = tool("create_purchase_order", "不应成功");
        when(tool.call(anyString())).thenThrow(new IllegalStateException("连接中断",
                new ConnectException("连接中断")));
        ToolCallbackProvider provider = ToolCallbackProvider.from(tool);
        when(decisions.decide(eq(client), any(), any(ToolCallbackProvider.class), anyString(), eq("main"),
                anyInt(), anyInt(), anyBoolean()))
                .thenReturn(call("create_purchase_order", "{\"sku\":\"A\"}"))
                .thenReturn(finish("建单状态未确认，请先核实后再操作。"));

        assertEquals("建单状态未确认，请先核实后再操作。", loop.runDetailed("main", client, provider,
                "创建采购单", null, 3, null, null));
        verify(tool, times(1)).call(anyString());
    }

    @Test
    void shouldSkipSecondRetryWhenTaskTimeIsInsufficient() throws Exception {
        properties.setTaskTimeoutMillis(100);
        ToolCallback tool = tool("query_inventory_snapshot", "不应成功");
        when(tool.call(anyString())).thenThrow(new BusinessException(503, "暂时不可用"));
        ToolCallbackProvider provider = ToolCallbackProvider.from(tool);
        when(decisions.decide(eq(client), any(), any(ToolCallbackProvider.class), anyString(), eq("main"),
                anyInt(), anyInt(), anyBoolean()))
                .thenReturn(call("query_inventory_snapshot", "{\"keyword\":\"商品A\"}"))
                .thenReturn(finish("当前库存暂时无法核实。"));

        assertEquals("当前库存暂时无法核实。", loop.runDetailed("main", client, provider,
                "查询库存", null, 3, null, null));
        verify(tool, times(1)).call(anyString());
    }

    private ToolCallback tool(String name, String response) {
        ToolCallback callback = mock(ToolCallback.class);
        ToolDefinition definition = mock(ToolDefinition.class);
        when(definition.name()).thenReturn(name);
        when(callback.getToolDefinition()).thenReturn(definition);
        when(callback.call(any(String.class))).thenReturn(response);
        return callback;
    }

    private int countOccurrences(String value, String fragment) {
        int count = 0;
        int index = 0;
        while ((index = value.indexOf(fragment, index)) >= 0) {
            count++;
            index += fragment.length();
        }
        return count;
    }

    /** 模拟 AgentDecisionService 先登记模型的原生工具调用，再交给执行器。 */
    static AgentDecision beginNativeRound(AgentWorkingMemory memory, AgentDecision decision) {
        boolean batch = decision.action() == AgentAction.CALL_TOOLS;
        List<AgentDecision.ToolCall> calls = batch ? decision.calls() : List.of(
                new AgentDecision.ToolCall(decision.purpose(), decision.toolName(), decision.toolArguments()));
        var withIds = calls.stream().map(call -> new AgentDecision.ToolCall(
                call.purpose(), call.toolName(), call.toolArguments(), UUID.randomUUID().toString())).toList();
        memory.beginNativeRound(AssistantMessage.builder().content("").toolCalls(withIds.stream()
                .map(call -> new AssistantMessage.ToolCall(
                        call.id(), "function", call.toolName(), call.toolArguments().toString()))
                .toList()).build());
        return new AgentDecision(decision.action(), decision.purpose(), decision.toolName(), decision.toolArguments(),
                null, batch ? withIds : null, decision.parallel(), batch ? null : withIds.get(0).id());
    }

    /** 模型实际看到的工具结果只在 nativeMessages，工作记忆不再保留重复副本。 */
    private static boolean nativeContextContains(AgentWorkingMemory memory, String text) {
        return memory.nativeMessages().stream()
                .filter(ToolResponseMessage.class::isInstance)
                .map(ToolResponseMessage.class::cast)
                .flatMap(message -> message.getResponses().stream())
                .anyMatch(response -> response.responseData() != null
                        && response.responseData().contains(text));
    }
}
