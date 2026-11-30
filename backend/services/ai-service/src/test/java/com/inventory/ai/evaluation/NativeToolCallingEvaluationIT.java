package com.inventory.ai.evaluation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.inventory.ai.config.DeepSeekThinkingDisabledSerializer;
import com.inventory.ai.diagnostics.AiDiagnosticTrace;
import com.inventory.ai.agent.AgentDecisionService;
import com.inventory.ai.agent.AgentLoopExecutor;
import com.inventory.ai.agent.AgentLoopProperties;
import com.inventory.ai.agent.AgentWorkingMemory;
import com.inventory.ai.resilience.ExternalDependencyIsolationExecutor;
import com.inventory.ai.skill.AgentSkillRegistry;
import com.inventory.ai.tool.KnowledgeSearchTool;
import com.inventory.common.UserContext;
import io.github.resilience4j.bulkhead.BulkheadRegistry;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.deepseek.DeepSeekChatModel;
import org.springframework.ai.deepseek.DeepSeekChatOptions;
import org.springframework.ai.deepseek.api.DeepSeekApi;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;
import reactor.core.publisher.Flux;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.http.codec.json.Jackson2JsonDecoder;
import org.springframework.http.codec.json.Jackson2JsonEncoder;
import org.springframework.web.client.RestClient;
import org.springframework.web.reactive.function.client.WebClient;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.Mockito.mock;

/**
 * 原生 Tool Calling 改造前后的五题对照评测入口。
 *
 * <p>baseline 必须在改造前的源码快照运行，native 使用当前源码。知识题使用已归档的
 * firstTop4，业务题使用固定桩，不启动 Spring 上下文、不访问业务库。</p>
 */
class NativeToolCallingEvaluationIT {

    private static final String ENABLED = "native.tool.evaluation.enabled";
    private static final String MODE = "native.tool.evaluation.mode";
    private static final String CASES_RESOURCE = "rag-evaluation/results/regression-20261006/current-50-v2/cases.jsonl";
    private static final ObjectMapper MAPPER = new ObjectMapper().findAndRegisterModules();

    @Test
    void executeFrozenCases() throws Exception {
        assumeTrue(Boolean.parseBoolean(System.getProperty(ENABLED, "false")), "未开启原生工具评测");
        String mode = System.getProperty(MODE, "native");
        assumeTrue(Set.of("baseline", "native").contains(mode), "未知评测模式");
        boolean nativeImplementation = java.util.Arrays.stream(AgentWorkingMemory.class.getMethods())
                .anyMatch(method -> method.getName().equals("nativeMessages"));
        if (nativeImplementation != mode.equals("native")) {
            throw new IllegalArgumentException("评测标签与源码不一致：baseline 只能在改造前的独立源码快照运行");
        }
        String apiKey = System.getenv("DEEPSEEK_API_KEY");
        assumeTrue(apiKey != null && !apiKey.isBlank(), "缺少 DEEPSEEK_API_KEY");

        Path output = outputDirectory();
        Files.createDirectories(output);
        List<CaseInput> cases = frozenCases();
        for (CaseInput item : cases) {
            CaseResult result = execute(new LiveModel(apiKey), item, mode);
            append(output.resolve("cases.jsonl"), result);
        }
        write(output.resolve("metadata.json"), Map.of(
                "mode", mode, "caseIds", cases.stream().map(CaseInput::caseId).toList(),
                "model", "deepseek-v4-flash", "knowledge", "Q01/Q19/Q34 使用归档 firstTop4；不查询知识库或业务库",
                "createdAt", Instant.now().toString()));
    }

    private CaseResult execute(LiveModel model, CaseInput item, String mode) {
        long started = System.nanoTime();
        try (AiDiagnosticTrace.Session trace = AiDiagnosticTrace.open("native-tool-" + item.caseId())) {
            UserContext.setRoleId(item.roleId());
            UserContext.setUserId(9001L);
            UserContext.setMerchantId(10L);
            AgentLoopProperties properties = new AgentLoopProperties();
            properties.setMainMaxSteps(8);
            AgentDecisionService decisions = new AgentDecisionService(MAPPER,
                    new ExternalDependencyIsolationExecutor(CircuitBreakerRegistry.ofDefaults(), BulkheadRegistry.ofDefaults()), properties);
            ExecutorService toolExecutor = Executors.newFixedThreadPool(3);
            AgentLoopExecutor loop = new AgentLoopExecutor(decisions, MAPPER, properties, new AgentSkillRegistry(), toolExecutor);
            ChatClient client = ChatClient.builder(model).defaultSystem(systemPrompt()).build();
            try {
                String objective = "可信登录角色=" + item.roleId() + "。用户问题：" + item.question();
                boolean streaming = Boolean.parseBoolean(System.getProperty("native.tool.evaluation.streaming", "true"));
                String answer = streaming
                        ? loop.runDetailed("main", client, fixedTools(item), objective, "", properties.getMainMaxSteps(),
                        AgentLoopExecutor.ProgressListener.NOOP, ignored -> { })
                        : loop.runDetailed("main", client, fixedTools(item), objective, "", properties.getMainMaxSteps(), null, null);
                return new CaseResult(item.caseId(), item.question(), mode, answer, model.requests(),
                        model.inputTokens(), elapsed(started), null, trace.snapshot());
            } catch (RuntimeException exception) {
                return new CaseResult(item.caseId(), item.question(), mode, null, model.requests(),
                        model.inputTokens(), elapsed(started), safeError(exception), trace.snapshot());
            } finally {
                toolExecutor.shutdownNow();
            }
        } finally { UserContext.clear(); }
    }

    private ToolCallbackProvider fixedTools(CaseInput item) {
        ToolCallback[] originals = MethodToolCallbackProvider.builder().toolObjects(
                mock(KnowledgeSearchTool.class)).build().getToolCallbacks();
        ToolCallback[] fixed = java.util.Arrays.stream(originals).map(original -> new ToolCallback() {
            @Override public org.springframework.ai.tool.definition.ToolDefinition getToolDefinition() { return original.getToolDefinition(); }
            @Override public String call(String arguments) {
                if (item.caseId().startsWith("Q") && !getToolDefinition().name().equals("search_knowledge"))
                    throw new IllegalStateException("固定测试环境未提供实时业务数据");
                return switch (getToolDefinition().name()) {
                    case "search_knowledge" -> item.facts();
                    case "query_inventory" -> "固定测试数据：测试商品甲，测试东仓，实时可用17件。";
                    case "query_purchase_orders" -> "固定测试数据：测试供应商，待入库采购订单TEST-PO-01，内部订单ID7001。";
                    case "query_purchase_order_detail" -> {
                        if (arguments == null || !arguments.contains("7001")) {
                            throw new IllegalArgumentException("采购订单详情只允许使用列表返回的订单ID 7001");
                        }
                        yield "固定测试数据：TEST-PO-01明细，测试商品甲，在途20件。";
                    }
                    default -> throw new IllegalStateException("固定样例未配置工具");
                };
            }
        }).toArray(ToolCallback[]::new);
        Set<String> visible = visibleTools(item.roleId());
        return () -> java.util.Arrays.stream(fixed).filter(callback -> visible.contains(callback.getToolDefinition().name()))
                .toArray(ToolCallback[]::new);
    }

    private Set<String> visibleTools(Long roleId) {
        if (Long.valueOf(1L).equals(roleId) || Long.valueOf(2L).equals(roleId)) {
            return Set.of("search_knowledge", "query_inventory", "query_purchase_orders", "query_purchase_order_detail");
        }
        if (Long.valueOf(4L).equals(roleId)) return Set.of("search_knowledge");
        return Set.of("search_knowledge", "query_inventory");
    }

    private String systemPrompt() {
        try (var input = Thread.currentThread().getContextClassLoader().getResourceAsStream("prompts/inventory-assistant-system.st")) {
            if (input == null) throw new IllegalStateException("缺少系统提示词");
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new IllegalStateException("读取系统提示词失败", exception);
        }
    }

    private List<CaseInput> frozenCases() throws IOException {
        Map<String, JsonNode> archived = new LinkedHashMap<>();
        try (var input = Thread.currentThread().getContextClassLoader().getResourceAsStream(CASES_RESOURCE)) {
            if (input == null) throw new IllegalStateException("缺少归档题集：" + CASES_RESOURCE);
            for (String line : new String(input.readAllBytes(), StandardCharsets.UTF_8).split("\\R")) {
                if (!line.isBlank()) {
                    JsonNode node = MAPPER.readTree(line);
                    archived.put(node.path("caseId").asText(), node);
                }
            }
        }
        List<CaseInput> result = new ArrayList<>();
        for (String id : List.of("Q01", "Q19", "Q34")) {
            JsonNode node = archived.get(id);
            if (node == null || !node.has("firstTop4")) throw new IllegalStateException("归档题目不完整：" + id);
            result.add(new CaseInput(id, node.path("question").asText(), node.path("roleId").asLong(),
                    MAPPER.writeValueAsString(node.path("firstTop4"))));
        }
        result.add(new CaseInput("S04", "分别查测试商品甲库存和测试供应商待入库采购单，只回答这两个结果。", 2L,
                "库存查询固定结果：测试商品甲在测试东仓可用库存 17 件。采购列表固定结果：ID 为 7001，订单编号 TEST-PO-01，状态待入库。"));
        result.add(new CaseInput("S05", "先找测试供应商待入库采购单，再查询这张单的明细，只回答商品和在途数量。", 2L,
                "采购列表固定结果：ID 为 7001，订单编号 TEST-PO-01，状态待入库。采购详情固定结果：采购单 ID 7001 的商品为测试商品甲，在途数量 20 件。"));
        return result;
    }

    private Path outputDirectory() {
        String configured = System.getProperty("native.tool.evaluation.output-dir", "backend/services/ai-service/target/native-tool-evaluation/baseline");
        Path root = Path.of(System.getProperty("maven.multiModuleProjectDirectory", ".")).toAbsolutePath().normalize();
        Path output = root.resolve(configured).normalize();
        if (!output.startsWith(root)) throw new IllegalArgumentException("评测输出必须位于仓库内");
        if (Files.exists(output)) throw new IllegalArgumentException("输出已存在，请换 RunId，不覆盖失败结果");
        return output;
    }

    private void append(Path path, Object value) throws IOException {
        Files.writeString(path, MAPPER.writeValueAsString(value) + System.lineSeparator(), StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }

    private void write(Path path, Object value) throws IOException {
        Files.writeString(path, MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(value), StandardCharsets.UTF_8);
    }

    private long elapsed(long started) { return (System.nanoTime() - started) / 1_000_000; }

    private String safeError(Exception exception) {
        String message = String.valueOf(exception.getMessage()).replaceAll("(?i)(bearer|api[-_]?key|token)\\s+[^\\s,;]+", "$1 ***");
        return exception.getClass().getSimpleName() + ": " + message.substring(0, Math.min(message.length(), 300));
    }

    private record CaseInput(String caseId, String question, Long roleId, String facts) { }
    private record CaseResult(String caseId, String question, String mode, String answer, List<Map<String, Object>> modelRequests,
                              long inputTokens, long latencyMillis, String failure, AiDiagnosticTrace.Trace trace) { }

    /** 委托 Spring AI 官方 DeepSeek 模型，保留 provider 原生 SSE 与工具消息处理。 */
    private static final class LiveModel implements ChatModel {
        private final DeepSeekChatModel delegate;
        private final List<Map<String, Object>> requests = new ArrayList<>();
        private long inputTokens;

        private LiveModel(String key) {
            ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
            mapper.registerModule(new SimpleModule().addSerializer(DeepSeekApi.ChatCompletionRequest.class,
                    new DeepSeekThinkingDisabledSerializer()));
            DeepSeekApi api = DeepSeekApi.builder().apiKey(key)
                    .restClientBuilder(RestClient.builder().messageConverters(converters -> {
                        converters.removeIf(converter -> converter instanceof MappingJackson2HttpMessageConverter);
                        converters.add(new MappingJackson2HttpMessageConverter(mapper));
                    }))
                    .webClientBuilder(WebClient.builder().codecs(codecs -> {
                        codecs.defaultCodecs().jackson2JsonEncoder(new Jackson2JsonEncoder(mapper));
                        codecs.defaultCodecs().jackson2JsonDecoder(new Jackson2JsonDecoder(mapper));
                    })).build();
            DeepSeekChatOptions options = DeepSeekChatOptions.builder().model("deepseek-v4-flash")
                    .temperature(0.0).maxTokens(1600).internalToolExecutionEnabled(false).build();
            delegate = DeepSeekChatModel.builder().deepSeekApi(api).defaultOptions(options).build();
        }
        private List<Map<String, Object>> requests() { return List.copyOf(requests); }
        private long inputTokens() { return inputTokens; }

        @Override public ChatResponse call(Prompt prompt) {
            try {
                ChatResponse response = delegate.call(prompt);
                record(prompt, response, "sync");
                return response;
            } catch (RuntimeException exception) {
                recordFailure(prompt, "sync", exception);
                throw exception;
            }
        }

        @Override public Flux<ChatResponse> stream(Prompt prompt) {
            final ChatResponse[] lastUsage = new ChatResponse[1];
            return delegate.stream(prompt).doOnNext(response -> {
                if (hasUsage(response)) lastUsage[0] = response;
            }).doOnComplete(() -> record(prompt, lastUsage[0], "stream"))
                    .doOnError(error -> recordFailure(prompt, "stream", error));
        }

        private boolean hasUsage(ChatResponse response) {
            return response != null && response.getMetadata() != null && response.getMetadata().getUsage() != null
                    && (response.getMetadata().getUsage().getPromptTokens() != null || response.getMetadata().getUsage().getCompletionTokens() != null);
        }

        private void record(Prompt prompt, ChatResponse response, String transport) {
            int promptTokens = hasUsage(response) && response.getMetadata().getUsage().getPromptTokens() != null
                    ? response.getMetadata().getUsage().getPromptTokens() : 0;
            int outputTokens = hasUsage(response) && response.getMetadata().getUsage().getCompletionTokens() != null
                    ? response.getMetadata().getUsage().getCompletionTokens() : 0;
            inputTokens += promptTokens;
            List<String> tools = prompt.getOptions() instanceof ToolCallingChatOptions options && options.getToolCallbacks() != null
                    ? options.getToolCallbacks().stream().map(callback -> callback.getToolDefinition().name()).toList() : List.of();
            String finishReason = response == null || response.getResult() == null || response.getResult().getMetadata() == null
                    ? "" : response.getResult().getMetadata().getFinishReason();
            Map<String, Object> request = Map.of("transport", transport, "finishReason", finishReason == null ? "" : finishReason,
                    "inputTokens", promptTokens, "outputTokens", outputTokens, "tools", tools);
            requests.add(request); AiDiagnosticTrace.event("model.response", request);
        }

        private void recordFailure(Prompt prompt, String transport, Throwable error) {
            List<String> tools = prompt.getOptions() instanceof ToolCallingChatOptions options && options.getToolCallbacks() != null
                    ? options.getToolCallbacks().stream().map(callback -> callback.getToolDefinition().name()).toList() : List.of();
            Map<String, Object> request = Map.of("transport", transport, "status", "failure", "errorType", error.getClass().getSimpleName(), "tools", tools);
            requests.add(request); AiDiagnosticTrace.event("model.response", request);
        }
    }
}
