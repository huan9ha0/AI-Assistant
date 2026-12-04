package com.inventory.ai.evaluation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.inventory.ai.agent.AgentDecisionService;
import com.inventory.ai.agent.AgentLoopExecutor;
import com.inventory.ai.agent.AgentLoopProperties;
import com.inventory.ai.dto.AiChatRequestDTO;
import com.inventory.ai.memory.AiConversationSummarizer;
import com.inventory.ai.memory.AiMemoryKeyResolver;
import com.inventory.ai.memory.AiMemoryProperties;
import com.inventory.ai.memory.ChatMemorySummaryRepository;
import com.inventory.ai.memory.SummarizingChatMemory;
import com.inventory.ai.resilience.ExternalDependencyIsolationExecutor;
import com.inventory.ai.service.impl.AiChatServiceImpl;
import com.inventory.ai.skill.AgentSkillRegistry;
import com.inventory.common.UserContext;
import io.github.resilience4j.bulkhead.BulkheadRegistry;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.memory.ChatMemoryRepository;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.definition.ToolDefinition;
import reactor.core.publisher.Flux;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** 验证正式摘要记忆在窗口裁剪后仍向正式 Agent 循环传递首轮信息。 */
class AgentContextStabilityTest {

    private static final String SKU = "SKU-1";
    private static final String FIRST_MARKER = "首轮确认 SKU-1";
    private static final String DISTRACTOR = "最近讨论 SKU-2";
    private static final String FILLER = "无关背景信息".repeat(18);
    private static final String CONVERSATION_ID = "context-stability-1";
    private final ObjectMapper mapper = new ObjectMapper();

    @AfterEach
    void clearContext() {
        UserContext.clear();
    }

    @Test
    void summarizesRealWindowAndPreservesFirstSkuForFinalToolCall() {
        AtomicInteger summaryCalls = new AtomicInteger();
        AtomicBoolean finalPromptHasSummary = new AtomicBoolean();
        AtomicBoolean toolCalled = new AtomicBoolean();
        ChatModel summaryModel = repeating(prompt -> {
            if (summaryCalls.incrementAndGet() == 1) {
                assertTrue(prompt.getContents().contains(FIRST_MARKER), "首次摘要输入必须含首轮 SKU");
            }
        }, "早期结论：首轮确认 SKU-1 是待查询对象；SKU-2 仅是后续对比干扰。");
        ChatModel decisionModel = scripted(prompt -> {
            if (prompt.getContents().contains("请查询首轮确认")) {
                assertTrue(prompt.getContents().contains("早期结论：首轮确认 SKU-1"), "最终决策必须看到摘要");
                assertFalse(prompt.getContents().contains(FIRST_MARKER + FILLER), "首轮原文不应仍在窗口中");
                finalPromptHasSummary.set(true);
            }
        }, answer("已记录。"), answer("继续。"), answer("明白。"), answer("已更新。"),
                calls(call("inventory", "query_inventory_snapshot", "{\"skuId\":1,\"warehouseId\":1}")),
                answer("SKU-1 在仓库 1 的可用库存为 330 件。"));

        InMemoryStore store = new InMemoryStore();
        AiMemoryProperties memoryProperties = memoryProperties();
        SummarizingChatMemory memory = memory(store, summaryModel, memoryProperties);
        ToolCallback inventory = inventoryTool(toolCalled);
        AiChatServiceImpl service = service(decisionModel, memory, memoryProperties, inventory);
        login();

        ask(service, FIRST_MARKER + FILLER);
        ask(service, "第二轮只补充背景：" + FILLER);
        ask(service, DISTRACTOR + "，但它只是干扰项。" + FILLER);
        ask(service, "第四轮继续讨论流程，不改变首轮确认对象。" + FILLER);

        String key = new AiMemoryKeyResolver(memoryProperties).resolveKey(10L, 3L, CONVERSATION_ID);
        assertTrue(summaryCalls.get() > 0, "必须触发真实摘要压缩");
        assertNotNull(store.findSummary(key), "压缩后必须保存摘要");
        assertTrue(store.findSummary(key).contains(SKU));
        assertFalse(store.findByConversationId(key).stream().map(Message::getText)
                .anyMatch(text -> text != null && text.contains(FIRST_MARKER)), "首轮原文必须已被裁掉");

        String answer = ask(service, "请查询首轮确认的 SKU 在仓库 1 的可用库存，只回答数量。");
        assertEquals("SKU-1 在仓库 1 的可用库存为 330 件。", answer);
        assertTrue(finalPromptHasSummary.get(), "摘要必须传入最终 Agent 决策");
        assertTrue(toolCalled.get(), "最终 Agent 必须执行库存工具");
    }

    /** 显式开启才使用真实模型，默认 Maven check 不产生模型费用。 */
    @Test
    @EnabledIfSystemProperty(named = "ai.evaluation.live", matches = "true")
    void liveModelAlsoRetainsFirstSkuAfterCompression() {
        String apiKey = System.getenv("DEEPSEEK_API_KEY");
        assumeTrue(apiKey != null && !apiKey.isBlank(), "需要 DEEPSEEK_API_KEY");
        AiMemoryProperties properties = memoryProperties();
        InMemoryStore store = new InMemoryStore();
        ChatModel liveModel = MinimalAgentEvaluationIT.liveModel(apiKey);
        SummarizingChatMemory memory = memory(store, liveModel, properties);
        AtomicBoolean toolCalled = new AtomicBoolean();
        AiChatServiceImpl service = service(liveModel, memory, properties, inventoryTool(toolCalled));
        login();

        ask(service, FIRST_MARKER + "，最终查询时必须使用 skuId=1。" + FILLER);
        ask(service, "第二轮背景。" + FILLER);
        ask(service, DISTRACTOR + "，不要把它作为最终对象。" + FILLER);
        ask(service, "第四轮背景。" + FILLER);
        String result = ask(service, "请基于首轮确认的 SKU 查询仓库 1 可用库存；必须调用库存工具。只报告结果。");

        String key = new AiMemoryKeyResolver(properties).resolveKey(10L, 3L, CONVERSATION_ID);
        assertNotNull(store.findSummary(key), "真实模型路径也必须发生摘要");
        assertTrue(store.findSummary(key).contains(SKU), "真实摘要必须保留 SKU");
        assertFalse(store.findByConversationId(key).stream().map(Message::getText)
                .anyMatch(text -> text != null && text.contains(FIRST_MARKER)), "原文必须被裁掉");
        assertTrue(toolCalled.get(), "真实模型最终必须调用工具");
        assertTrue(result.contains("330"), "最终答案必须来自工具结果");
    }

    private AiChatServiceImpl service(ChatModel model, SummarizingChatMemory memory,
                                      AiMemoryProperties memoryProperties, ToolCallback inventory) {
        AgentLoopProperties loopProperties = new AgentLoopProperties();
        loopProperties.setMainMaxSteps(3);
        loopProperties.setMaxTotalDecisions(4);
        loopProperties.setMaxToolCalls(2);
        loopProperties.setTaskTimeoutMillis(10_000);
        ExternalDependencyIsolationExecutor isolation = isolation();
        AgentDecisionService decisions = new AgentDecisionService(mapper, isolation, loopProperties);
        AgentLoopExecutor loop = new AgentLoopExecutor(decisions, mapper, loopProperties, new AgentSkillRegistry());
        return new AiChatServiceImpl(ChatClient.builder(model).build(), ToolCallbackProvider.from(inventory), loop,
                loopProperties, new AiMemoryKeyResolver(memoryProperties), memory);
    }

    private SummarizingChatMemory memory(InMemoryStore store, ChatModel summaryModel, AiMemoryProperties properties) {
        return new SummarizingChatMemory(store, store,
                new AiConversationSummarizer(ChatClient.builder(summaryModel).build(), properties, isolation()), properties);
    }

    private ExternalDependencyIsolationExecutor isolation() {
        return new ExternalDependencyIsolationExecutor(CircuitBreakerRegistry.ofDefaults(), BulkheadRegistry.ofDefaults());
    }

    private AiMemoryProperties memoryProperties() {
        AiMemoryProperties properties = new AiMemoryProperties();
        properties.setMaxTokens(120);
        properties.setKeepRecentTokens(35);
        properties.setSummaryMaxCharacters(400);
        return properties;
    }

    private void login() {
        UserContext.setUserId(3L);
        UserContext.setRoleId(3L);
        UserContext.setMerchantId(10L);
    }

    private String ask(AiChatServiceImpl service, String message) {
        return service.chat(new AiChatRequestDTO(message, CONVERSATION_ID, "MESSAGE", null, null), null, null).answer();
    }

    private ToolCallback inventoryTool(AtomicBoolean called) {
        return new ToolCallback() {
            @Override public ToolDefinition getToolDefinition() {
                return ToolDefinition.builder().name("query_inventory_snapshot").description("查询库存")
                        .inputSchema("{\"type\":\"object\",\"properties\":{\"skuId\":{\"type\":\"integer\"},\"warehouseId\":{\"type\":\"integer\"}}}").build();
            }
            @Override public String call(String arguments) {
                try {
                    JsonNode args = mapper.readTree(arguments);
                    assertEquals(1, args.path("skuId").asInt());
                    assertEquals(1, args.path("warehouseId").asInt());
                } catch (Exception exception) {
                    throw new AssertionError("工具参数不是预期 SKU/仓库", exception);
                }
                called.set(true);
                return "SKU-1 在仓库 1 可用 330 件";
            }
        };
    }

    private static ChatModel scripted(java.util.function.Consumer<Prompt> verifier, ChatResponse... responses) {
        ArrayDeque<ChatResponse> queue = new ArrayDeque<>(List.of(responses));
        return new ChatModel() {
            @Override public ChatResponse call(Prompt prompt) { verifier.accept(prompt); return queue.remove(); }
            @Override public Flux<ChatResponse> stream(Prompt prompt) { return Flux.just(call(prompt)); }
        };
    }

    private static ChatModel repeating(java.util.function.Consumer<Prompt> verifier, String response) {
        return new ChatModel() {
            @Override public ChatResponse call(Prompt prompt) { verifier.accept(prompt); return answer(response); }
            @Override public Flux<ChatResponse> stream(Prompt prompt) { return Flux.just(call(prompt)); }
        };
    }

    private static AssistantMessage.ToolCall call(String id, String name, String arguments) {
        return new AssistantMessage.ToolCall(id, "function", name, arguments);
    }

    private static ChatResponse calls(AssistantMessage.ToolCall toolCall) {
        return response(AssistantMessage.builder().content("").toolCalls(List.of(toolCall)).build(), "TOOL_CALLS");
    }

    private static ChatResponse answer(String text) { return response(new AssistantMessage(text), "STOP"); }

    private static ChatResponse response(AssistantMessage message, String reason) {
        return new ChatResponse(List.of(new Generation(message, ChatGenerationMetadata.builder().finishReason(reason).build())));
    }

    private static final class InMemoryStore implements ChatMemoryRepository, ChatMemorySummaryRepository {
        private final Map<String, List<Message>> messages = new HashMap<>();
        private final Map<String, String> summaries = new HashMap<>();
        @Override public List<String> findConversationIds() { return List.copyOf(messages.keySet()); }
        @Override public List<Message> findByConversationId(String id) { return List.copyOf(messages.getOrDefault(id, List.of())); }
        @Override public void saveAll(String id, List<Message> values) { messages.put(id, List.copyOf(values)); }
        @Override public void deleteByConversationId(String id) { messages.remove(id); summaries.remove(id); }
        @Override public String findSummary(String id) { return summaries.get(id); }
        @Override public void saveSummary(String id, String summary) { summaries.put(id, summary); }
    }
}
