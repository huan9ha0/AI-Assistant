package com.inventory.ai.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.inventory.ai.resilience.ExternalDependencyIsolationExecutor;
import com.inventory.ai.skill.AgentSkillRegistry;
import io.github.resilience4j.bulkhead.BulkheadRegistry;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.definition.ToolDefinition;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;

/** 原生模型消息经过真实 Java 循环，不联网、不读业务库。 */
class NativeToolLoopTest {
    private final AgentLoopProperties properties = new AgentLoopProperties();
    private final List<Prompt> prompts = new ArrayList<>();

    @Test
    void singleCallReturnsMatchingIdAndSchemaOnlyViaOptions() {
        run(List.of(calls(call("c1", "query_inventory", "{}")), answer("17件")),
                tool("query_inventory", arguments -> "17件"));
        var options = (ToolCallingChatOptions) prompts.get(0).getOptions();
        assertFalse(options.getInternalToolExecutionEnabled());
        assertEquals("query_inventory", options.getToolCallbacks().get(0).getToolDefinition().name());
        assertFalse(prompts.get(0).getContents().contains("inputSchema"));
        assertEquals("c1", results(prompts.get(1)).get(0).id());
        assertTrue(results(prompts.get(1)).get(0).responseData().contains("17件"));
        assertTrue(prompts.get(1).getInstructions().stream().anyMatch(message -> message instanceof AssistantMessage
                assistant && assistant.getToolCalls().get(0).id().equals("c1")));
    }

    @Test
    void mixedSuccessFailureRetainsBothResults() {
        run(List.of(calls(call("a", "query_inventory", "{}"), call("b", "query_purchase_orders", "{}")), answer("有限结果")),
                tool("query_inventory", arguments -> { throw new IllegalStateException("固定故障"); }),
                tool("query_purchase_orders", arguments -> "TEST-PO-01"));
        var results = results(prompts.get(1));
        assertEquals(List.of("a", "b"), results.stream().map(ToolResponseMessage.ToolResponse::id).toList());
        assertTrue(results.get(0).responseData().contains("失败"));
        assertTrue(results.get(1).responseData().contains("TEST-PO-01"));
    }

    @Test
    void dependentCallsUseNextDecisionAndKeepHistory() {
        AtomicInteger listed = new AtomicInteger();
        run(List.of(calls(call("list", "query_purchase_orders", "{}")),
                        calls(call("detail", "query_purchase_order_detail", "{\"orderId\":7001}")), answer("20件")),
                tool("query_purchase_orders", arguments -> { listed.incrementAndGet(); return "7001"; }),
                tool("query_purchase_order_detail", arguments -> { assertEquals(1, listed.get()); return "20件"; }));
        assertEquals(3, prompts.size());
        assertEquals(2, prompts.get(2).getInstructions().stream().filter(ToolResponseMessage.class::isInstance).count());
    }

    @Test
    void unknownToolAndMalformedArgumentsDoNotBlockGoodItem() {
        run(List.of(calls(call("bad", "query_inventory", "broken"),
                        call("unknown", "write_order", "{}"), call("ok", "query_purchase_orders", "{}")), answer("有限结果")),
                tool("query_inventory", arguments -> fail("非法参数不能执行")),
                tool("query_purchase_orders", arguments -> "有效订单"));
        assertEquals(3, results(prompts.get(1)).size());
        assertTrue(results(prompts.get(1)).get(0).responseData().contains("失败"));
        assertTrue(results(prompts.get(1)).get(1).responseData().contains("无权"));
        assertTrue(results(prompts.get(1)).get(2).responseData().contains("有效订单"));
    }

    @Test
    void nonObjectArgumentsReturnSpecificFailureForOriginalId() {
        run(List.of(calls(call("array", "query_inventory", "[]")), answer("无法查询")),
                tool("query_inventory", arguments -> fail("数组参数不能执行")));
        assertEquals("array", results(prompts.get(1)).get(0).id());
        assertTrue(results(prompts.get(1)).get(0).responseData().contains("JSON 对象"));
    }

    @Test
    void eachNativeCallConsumesToolBudget() {
        properties.setMaxToolCalls(1);
        run(List.of(calls(call("a", "query_inventory", "{}"), call("b", "query_purchase_orders", "{}")), answer("完成")),
                tool("query_inventory", arguments -> "17件"),
                tool("query_purchase_orders", arguments -> fail("预算已用完")));
        assertTrue(results(prompts.get(1)).get(1).responseData().contains("上限"));
        assertTrue(((ToolCallingChatOptions) prompts.get(1).getOptions()).getToolCallbacks().isEmpty());
    }

    @Test
    void overlargeBatchReturnsEveryIdWithoutExecuting() {
        properties.setMaxBatchCalls(1);
        run(List.of(calls(call("a", "query_inventory", "{}"), call("b", "query_inventory", "{\"keyword\":\"甲\"}")), answer("完成")),
                tool("query_inventory", arguments -> fail("超限批量不能执行")));
        assertEquals(2, results(prompts.get(1)).size());
        assertTrue(results(prompts.get(1)).stream().allMatch(result -> result.responseData().contains("批量上限")));
    }

    @Test
    void duplicateParametersStillReturnResultForCorrectIds() {
        run(List.of(calls(call("first", "query_inventory", "{}"), call("repeat", "query_inventory", "{}")), answer("完成")),
                tool("query_inventory", arguments -> "17件"));
        var results = results(prompts.get(1));
        assertTrue(results.get(0).responseData().startsWith("成功"));
        assertTrue(results.get(1).responseData().contains("重复调用"));
    }

    @Test
    void nativeHistoryKeepsIdsAndBoundsEvidenceBody() {
        properties.setMaxEvidenceCharacters(1000);
        var memory = new AgentWorkingMemory("固定目标", "", properties);
        for (int index = 0; index < 3; index++) {
            String id = "id" + index;
            memory.beginNativeRound(AssistantMessage.builder().content("")
                    .toolCalls(List.of(call(id, "query_inventory", "{}"))).build());
            memory.selectNativeCall(id);
            memory.addEvidence("查询", "query_inventory", "{}", "固定结果".repeat(200), index != 0);
            memory.completeNativeRound();
        }
        var results = memory.nativeMessages().stream().filter(ToolResponseMessage.class::isInstance)
                .map(ToolResponseMessage.class::cast).flatMap(message -> message.getResponses().stream()).toList();
        assertEquals(List.of("id0", "id1", "id2"), results.stream().map(ToolResponseMessage.ToolResponse::id).toList());
        assertTrue(results.get(0).responseData().startsWith("失败"));
        assertTrue(results.stream().mapToInt(result -> result.responseData().length()).sum() <= 1000);
    }

    private List<String> names(Prompt prompt) {
        return ((ToolCallingChatOptions) prompt.getOptions()).getToolCallbacks().stream()
                .map(callback -> callback.getToolDefinition().name()).toList();
    }

    private List<ToolResponseMessage.ToolResponse> results(Prompt prompt) {
        return prompt.getInstructions().stream().filter(ToolResponseMessage.class::isInstance)
                .map(ToolResponseMessage.class::cast).reduce((first, last) -> last).orElseThrow().getResponses();
    }

    private void run(List<ChatResponse> replies, ToolCallback... tools) {
        AtomicInteger request = new AtomicInteger();
        ChatModel model = prompt -> { prompts.add(prompt); return replies.get(request.getAndIncrement()); };
        var isolation = new ExternalDependencyIsolationExecutor(CircuitBreakerRegistry.ofDefaults(), BulkheadRegistry.ofDefaults());
        var service = new AgentDecisionService(new ObjectMapper(), isolation, properties);
        new AgentLoopExecutor(service, new ObjectMapper(), properties, new AgentSkillRegistry())
                .runDetailed("main", ChatClient.builder(model).build(), ToolCallbackProvider.from(tools), "固定目标", null, 5, null, null);
    }

    private ToolCallback tool(String name, Function<String, String> action) {
        return new ToolCallback() {
            public ToolDefinition getToolDefinition() { return ToolDefinition.builder().name(name).description("固定查询")
                    .inputSchema("{\"type\":\"object\",\"properties\":{}}").build(); }
            public String call(String arguments) { return action.apply(arguments); }
        };
    }

    private AssistantMessage.ToolCall call(String id, String name, String arguments) {
        return new AssistantMessage.ToolCall(id, "function", name, arguments);
    }

    private ChatResponse calls(AssistantMessage.ToolCall... calls) {
        return new ChatResponse(List.of(new Generation(AssistantMessage.builder().content("仅用于本轮工具选择")
                .toolCalls(List.of(calls)).build(), ChatGenerationMetadata.builder().finishReason("TOOL_CALLS").build())));
    }

    private ChatResponse answer(String text) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text),
                ChatGenerationMetadata.builder().finishReason("STOP").build())));
    }
}
