package com.inventory.ai.evaluation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.inventory.ai.agent.AgentDecisionService;
import com.inventory.ai.agent.AgentLoopExecutor;
import com.inventory.ai.agent.AgentLoopProperties;
import com.inventory.ai.config.AiChatConfig;
import com.inventory.ai.config.DeepSeekThinkingDisabledSerializer;
import com.inventory.ai.diagnostics.AiDiagnosticTrace;
import com.inventory.ai.dto.AiChatRequestDTO;
import com.inventory.ai.memory.AiMemoryKeyResolver;
import com.inventory.ai.memory.AiMemoryProperties;
import com.inventory.ai.query.AnalyticsQueryTool;
import com.inventory.ai.query.BusinessQueryTool;
import com.inventory.ai.query.QueryTemplateRegistry;
import com.inventory.ai.resilience.ExternalDependencyIsolationExecutor;
import com.inventory.ai.service.impl.AiChatServiceImpl;
import com.inventory.ai.skill.AgentSkillRegistry;
import com.inventory.ai.tool.KnowledgeSearchTool;
import com.inventory.common.UserContext;
import com.inventory.common.exception.BusinessException;
import io.github.resilience4j.bulkhead.BulkheadRegistry;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.memory.MessageWindowChatMemory;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.deepseek.DeepSeekChatModel;
import org.springframework.ai.deepseek.DeepSeekChatOptions;
import org.springframework.ai.deepseek.api.DeepSeekApi;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.http.codec.json.Jackson2JsonDecoder;
import org.springframework.http.codec.json.Jackson2JsonEncoder;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.web.client.RestClient;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Flux;
import reactor.netty.http.client.HttpClient;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

/** 从正式会话服务送入问题，用固定回包隔离外部工具。真实模型需显式开启。 */
class MinimalAgentEvaluationIT {
    private static final String RESOURCE = "agent-evaluation/minimal-v1.json";
    private static final String MODEL = "deepseek-v4-flash";
    private static final ObjectMapper MAPPER = new ObjectMapper().findAndRegisterModules();
    private static final QueryTemplateRegistry QUERIES = new QueryTemplateRegistry();
    private static final String BOUNDARY = "正式会话服务、内存消息窗口、固定工具回包。"
            + "延迟包含模型往返，测试不覆盖 HTTP、Redis 摘要、真实检索或数据库访问。";

    @Test
    @EnabledIfSystemProperty(named = "minimal.agent.enabled", matches = "true")
    void executeSelectedCases() throws Exception {
        Dataset dataset = dataset();
        List<CaseInput> selected = select(dataset.cases(), System.getProperty("minimal.agent.case-ids", ""));
        String key = System.getenv("DEEPSEEK_API_KEY");
        if (key == null || key.isBlank()) throw new IllegalStateException("缺少 DEEPSEEK_API_KEY");

        boolean liveAnalysis = Boolean.getBoolean("minimal.agent.analysis");
        if (System.getProperty("minimal.agent.case-ids", "").isBlank()) {
            selected = selected.stream().filter(item -> (item.analysis() != null) == liveAnalysis).toList();
        }
        if (selected.isEmpty() || selected.stream().anyMatch(item -> (item.analysis() != null) != liveAnalysis)) {
            throw new IllegalArgumentException("A03–A07 请用 analysis-run；普通题请用 run");
        }

        Path output = outputDirectory(System.getProperty("minimal.agent.run-id", UUID.randomUUID().toString()));
        ChatModel model = liveModel(key);
        ChatClient judge = Boolean.getBoolean("minimal.agent.judge") ? ChatClient.builder(model).build() : null;
        writeJson(output.resolve("metadata.json"), Map.of(
                "datasetVersion", dataset.version(), "datasetSha256", HexFormat.of().formatHex(
                        MessageDigest.getInstance("SHA-256").digest(datasetBytes())),
                "annotationStatus", dataset.status(), "rubricVersion", MinimalAgentJudge.version(),
                "agentModel", MODEL, "judgeModel", judge == null ? "关闭" : MODEL,
                "createdAt", Instant.now().toString(), "boundary", liveAnalysis ? AnalysisDatabase.BOUNDARY : BOUNDARY,
                "agentTurnBudget", Budget.configured(),
                "caseIds", selected.stream().map(CaseInput::id).toList()));

        List<ReviewedResult> results = runCases(model, judge, selected, output);
        assertTrue(results.stream().allMatch(row -> passesRunGate(row.result().checks(), row.result().performance(),
                        row.taskJudge(), row.pathJudge())),
                "执行、客观断言、工程预算或裁判协议未通过，见 " + output.resolve("report.md"));
    }

    static boolean passesRunGate(Checks checks, Performance performance, JudgeResult task, JudgeResult path) {
        return checks.passed() && "PASS".equals(performance.status())
                && (task == null || task.error() == null) && (path == null || path.error() == null);
    }

    static List<ReviewedResult> runCases(ChatModel model, ChatClient judge, List<CaseInput> selected,
                                        Path output) throws IOException {
        List<ReviewedResult> results = new ArrayList<>();
        for (CaseInput item : selected) {
            CaseResult result = execute(model, item);
            ReviewedResult reviewed = new ReviewedResult(result,
                    judge == null || result.failure() != null ? null : judgeTask(judge, item, result),
                    judge == null || result.failure() != null ? null : judgePath(judge, item, result));
            Files.writeString(output.resolve("cases.jsonl"),
                    MAPPER.writeValueAsString(reviewed) + System.lineSeparator(),
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            results.add(reviewed);
        }
        String narrative = report(results);
        if (selected.stream().anyMatch(item -> item.analysis() != null)) {
            narrative = narrative.replace(BOUNDARY, AnalysisDatabase.BOUNDARY)
                    .replace("固定工具执行次数", "工具执行次数");
        }
        Files.writeString(output.resolve("report.md"), narrative);
        return List.copyOf(results);
    }

    static CaseResult execute(ChatModel model, CaseInput item) {
        List<ToolCall> calls = new ArrayList<>();
        AiChatConfig config = item.analysis() == null
                ? new AiChatConfig(mock(KnowledgeSearchTool.class), mock(BusinessQueryTool.class),
                        mock(AnalyticsQueryTool.class), QUERIES)
                : AnalysisDatabase.config(QUERIES);
        ToolCallbackProvider tools = config.mainAgentTools();
        MeasuredModel measured = new MeasuredModel(model);
        ChatClient client = config.mainAgentDecisionClient(measured);
        AgentLoopProperties properties = new AgentLoopProperties();
        AgentDecisionService decisions = new AgentDecisionService(MAPPER,
                new ExternalDependencyIsolationExecutor(CircuitBreakerRegistry.ofDefaults(), BulkheadRegistry.ofDefaults()),
                properties);
        AgentLoopExecutor loop = new AgentLoopExecutor(decisions, MAPPER, properties, new AgentSkillRegistry());
        AiMemoryProperties memory = new AiMemoryProperties();
        List<TurnResult> turns = new ArrayList<>();
        String failure = null;
        AiDiagnosticTrace.Trace trace;
        long elapsedMillis;
        try (AiDiagnosticTrace.Session session = AiDiagnosticTrace.open("minimal-agent-" + item.id())) {
            UserContext.setRoleId(item.roleId());
            UserContext.setUserId(item.userId());
            UserContext.setMerchantId(item.merchantId());
            AiChatServiceImpl service = new AiChatServiceImpl(client, () -> Arrays.stream(tools.getToolCallbacks())
                    .map(callback -> item.analysis() == null ? fixedCallback(callback, item, calls, turns)
                            : AnalysisDatabase.record(callback, calls, turns)).toArray(ToolCallback[]::new),
                    loop, properties, new AiMemoryKeyResolver(memory),
                    MessageWindowChatMemory.builder().maxMessages(memory.getHardMaxMessages()).build());

            String conversationId = UUID.randomUUID().toString();
            long started = System.nanoTime();
            try {
                for (String question : item.turns()) {
                    Counters before = measured.counters();
                    long turnStart = System.nanoTime();
                    String answer = service.chat(new AiChatRequestDTO(question, conversationId, "MESSAGE", null, null),
                            null, null).answer();
                    turns.add(new TurnResult(question, answer, elapsed(turnStart), measured.counters().since(before)));
                }
            } catch (RuntimeException exception) {
                failure = exception.getClass().getSimpleName();
            }
            elapsedMillis = elapsed(started);
            trace = session.snapshot();
        } finally {
            UserContext.clear();
        }
        return new CaseResult(item.id(), item.set(), item.roleId(), item.referenceAnswer(), item.facts(),
                List.copyOf(turns), List.copyOf(calls), trace, elapsedMillis, measured.counters().since(Counters.ZERO),
                Budget.configured().evaluate(turns, item.turns().size()), failure,
                check(item, calls, turns, trace, failure), new HumanReview("pending", null, null, ""));
    }

    /** 正式配置负责筛选和定义工具，测试回调记录参数后只读取题目内的固定数据。 */
    private static ToolCallback fixedCallback(ToolCallback original, CaseInput item, List<ToolCall> calls,
                                              List<TurnResult> turns) {
        ToolDefinition definition = original.getToolDefinition();
        JsonNode schema;
        try {
            schema = MAPPER.readTree(definition.inputSchema());
        } catch (IOException exception) {
            throw new IllegalStateException("工具 Schema 无法解析：" + definition.name(), exception);
        }
        return new ToolCallback() {
            @Override
            public ToolDefinition getToolDefinition() {
                return definition;
            }

            @Override
            public String call(String arguments) {
                String name = getToolDefinition().name();
                int turn = turns.size() + 1;
                JsonNode parsed;
                try {
                    parsed = MAPPER.readTree(arguments);
                } catch (IOException | IllegalArgumentException exception) {
                    parsed = null;
                }
                JsonNode params = parsed;
                Reply reply = null;
                if (schemaKeysMatch(schema, params)) {
                    reply = item.replies().stream().filter(value -> value.tool().equals(name)
                            && value.turn() == turn && matchesArgs(value.args(), params)).findFirst().orElse(null);
                }
                Integer error = reply == null ? Integer.valueOf(400) : reply.errorCode();
                String feedback = reply == null ? "固定样例不支持此工具或参数" : reply.result();
                calls.add(new ToolCall(turn, name, arguments, reply != null,
                        error == null ? feedback : null, error, error == null ? null : feedback));
                if (error != null) throw new BusinessException(error, feedback);
                return feedback;
            }
        };
    }

    private static boolean schemaKeysMatch(JsonNode schema, JsonNode params) {
        if (params == null || !params.isObject()) return false;
        var names = params.fieldNames();
        while (names.hasNext()) {
            if (!schema.path("properties").has(names.next())) return false;
        }
        for (JsonNode required : schema.path("required")) {
            JsonNode value = params.path(required.asText());
            if (value.isMissingNode() || value.isNull() || value.isTextual() && value.asText().isBlank()) return false;
        }
        return true;
    }

    /**
     * 分页参数只影响返回条数，不改变业务语义；模型取 200 条再自己挑第一条同样合理。
     * 因此它们不参与固定回包匹配，避免把「先多取再筛」误判成参数错误。
     */
    private static final java.util.Set<String> PAGE_ARGS = java.util.Set.of("limit", "offset");

    static boolean matchesArgs(Map<String, JsonNode> required, JsonNode actual) {
        return actual != null && actual.isObject()
                && required.entrySet().stream()
                .filter(entry -> !PAGE_ARGS.contains(entry.getKey()))
                .allMatch(entry -> entry.getValue().equals(actual.get(entry.getKey())));
    }

    static Checks check(CaseInput item, List<ToolCall> calls, List<TurnResult> turns,
                        AiDiagnosticTrace.Trace trace, String failure) {
        List<String> outcome = new ArrayList<>();
        List<String> path = new ArrayList<>();
        if (failure != null || turns.size() != item.turns().size()) outcome.add("会话未执行完毕");
        for (int i = 0; i < turns.size(); i++) {
            String regex = item.answerRegexes().get(i);
            if (regex != null && !Pattern.matches(regex, turns.get(i).answer())) {
                outcome.add("第 " + (i + 1) + " 轮回答未满足确定性答案");
            }
        }
        for (String forbidden : item.forbiddenAnswerText()) {
            if (turns.stream().anyMatch(turn -> turn.answer().contains(forbidden))) {
                outcome.add("回答包含禁止输出的标记：" + forbidden);
            }
        }
        if (item.forbiddenTools() != null) {
            calls.stream().map(ToolCall::tool).filter(item.forbiddenTools()::contains).distinct()
                    .forEach(tool -> path.add("本题不应使用该工具：" + tool));
        }
        if (item.forbidsToolCall() && !calls.isEmpty()) {
            path.add("本题不应调用工具，实际调用了：" + calls.stream().map(ToolCall::tool).distinct().toList());
        }
        for (Reply reply : item.replies()) {
            if (!reply.isRequired()) continue;
            if (calls.stream().noneMatch(call -> call.turn() == reply.turn() && call.tool().equals(reply.tool())
                    && call.matchedFixture())) {
                path.add("第 " + reply.turn() + " 轮缺少符合参数要求的调用：" + reply.tool());
            }
        }
        for (ToolCall call : calls) {
            if (!call.matchedFixture()) path.add("第 " + call.turn() + " 轮存在未预期的工具或参数：" + call.tool());
        }
        List<AiDiagnosticTrace.Event> requests = trace.events().stream()
                .filter(event -> "agent.tool.request".equals(event.type())).toList();
        trace.events().stream().filter(event -> "agent.tool.skipped".equals(event.type()))
                .forEach(event -> path.add("提出了被执行器拦截的调用：" + event.fields().get("tool")));
        if (item.sequentialTools().size() > 1) {
            List<String> requestedTools = requests.stream().map(event -> String.valueOf(event.fields().get("tool")))
                    .filter(item.sequentialTools()::contains).distinct().toList();
            boolean sameBatch = trace.events().stream().filter(event -> "agent.tools.batch".equals(event.type()))
                    .anyMatch(event -> event.fields().get("tools") instanceof List<?> batch
                            && batch.containsAll(item.sequentialTools()));
            // 只要求这些工具按声明顺序先后出现；中间插入取证类调用是允许的
            int lastIndex = -1;
            boolean ordered = true;
            for (String tool : item.sequentialTools()) {
                int index = requestedTools.indexOf(tool);
                if (index <= lastIndex) { ordered = false; break; }
                lastIndex = index;
            }
            if (sameBatch || !ordered) path.add("依赖工具未按顺序分步调用");
        }
        for (String tool : item.singleRequestTools()) {
            if (requests.stream().filter(event -> tool.equals(event.fields().get("tool"))).count() != 1) {
                path.add("只应由模型发起一次调用：" + tool);
            }
        }
        if (trace.droppedEvents() > 0) path.add("轨迹存在丢失事件");
        if (trace.events().stream().anyMatch(event -> "agent.run.completed".equals(event.type())
                && "FALLBACK".equals(event.fields().get("outcome")))) {
            outcome.add("Agent 降级收尾");
        }
        for (var event : trace.events()) {
            if ("agent.decision.request".equals(event.type())
                    && event.fields().get("availableTools") instanceof List<?> visible
                    && item.forbiddenVisibleTools().stream().anyMatch(visible::contains)) {
                path.add("模型可见工具超出可信角色权限");
                break;
            }
        }
        if (item.analysis() != null) item.analysis().verify(calls, trace, path);
        return new Checks(List.copyOf(outcome), List.copyOf(path));
    }

    private static Usage tokensFrom(ChatResponse response) {
        return response == null || response.getMetadata() == null ? null : response.getMetadata().getUsage();
    }

    private static boolean hasUsage(Usage usage) {
        return usage != null && usage.getPromptTokens() != null && usage.getPromptTokens() > 0
                && usage.getCompletionTokens() != null && usage.getCompletionTokens() >= 0;
    }

    /** 流式响应只计最后一个带用量的帧，每个样本独立统计。 */
    private static final class MeasuredModel implements ChatModel {
        private final ChatModel delegate;
        private int calls;
        private int unknown;
        private long input;
        private long output;

        private MeasuredModel(ChatModel delegate) {
            this.delegate = delegate;
        }

        @Override
        public ChatResponse call(Prompt prompt) {
            ChatResponse response = null;
            try {
                response = delegate.call(prompt);
                return response;
            } finally {
                record(tokensFrom(response));
            }
        }

        @Override
        public Flux<ChatResponse> stream(Prompt prompt) {
            return Flux.defer(() -> {
                AtomicReference<Usage> last = new AtomicReference<>();
                return Flux.defer(() -> delegate.stream(prompt)).doOnNext(frame -> {
                    Usage usage = tokensFrom(frame);
                    if (hasUsage(usage)) last.set(usage);
                }).doOnComplete(() -> record(last.get()))
                        .doOnError(error -> record(null)).doOnCancel(() -> record(null));
            });
        }

        private synchronized void record(Usage usage) {
            calls++;
            if (!hasUsage(usage)) {
                unknown++;
                return;
            }
            input += usage.getPromptTokens();
            output += usage.getCompletionTokens();
        }

        private synchronized Counters counters() {
            return new Counters(calls, unknown, input, output);
        }
    }

    private static JudgeResult judgeTask(ChatClient judge, CaseInput item, CaseResult result) {
        if (item.analysis() == null && item.answerRegexes().stream().allMatch(java.util.Objects::nonNull)) return null;
        return judge(judge, MinimalAgentJudge.TASK, Map.of("roleId", item.roleId(),
                "reference", item.referenceAnswer(), "facts", item.facts(), "turns",
                result.turns().stream().map(turn -> Map.of("question", turn.question(), "answer", turn.answer())).toList()));
    }

    private static JudgeResult judgePath(ChatClient judge, CaseInput item, CaseResult result) {
        if (item.forbidsToolCall()) return null;
        List<Map<String, Object>> events = result.trace().events().stream()
                .filter(event -> event.type().startsWith("agent.tool.") || event.type().equals("agent.tools.batch")
                        || event.type().equals("agent.skill.loaded"))
                .map(event -> Map.<String, Object>of("type", event.type(), "fields", event.fields()))
                .toList();
        return judge(judge, MinimalAgentJudge.PATH, Map.of("roleId", item.roleId(), "questions", item.turns(),
                "events", events, "calls", result.toolCalls()));
    }

    private static JudgeResult judge(ChatClient judge, String rubric, Map<String, ?> evidence) {
        UsageSummary usage = new UsageSummary(1, null, null, 1);
        try {
            ChatResponse response = judge.prompt().system(MinimalAgentJudge.SYSTEM + rubric)
                    .user(spec -> spec.text("{evidence}").param("evidence", MAPPER.valueToTree(evidence).toString()))
                    .call().chatResponse();
            Usage tokens = tokensFrom(response);
            if (hasUsage(tokens)) {
                usage = new UsageSummary(1, tokens.getPromptTokens().longValue(), tokens.getCompletionTokens().longValue(), 0);
            }
            return new JudgeResult(MinimalAgentJudge.parse(response.getResult().getOutput().getText()), usage, null);
        } catch (Exception exception) {
            return new JudgeResult(null, usage, exception.getClass().getSimpleName());
        }
    }

    static ChatModel liveModel(String key) {
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules()
                .registerModule(new SimpleModule().addSerializer(DeepSeekApi.ChatCompletionRequest.class,
                        new DeepSeekThinkingDisabledSerializer()));
        SimpleClientHttpRequestFactory http = new SimpleClientHttpRequestFactory();
        http.setConnectTimeout(10000);
        http.setReadTimeout(60000);
        DeepSeekApi api = DeepSeekApi.builder().apiKey(key)
                .restClientBuilder(RestClient.builder().requestFactory(http).messageConverters(converters -> {
                    converters.removeIf(converter -> converter instanceof MappingJackson2HttpMessageConverter);
                    converters.add(new MappingJackson2HttpMessageConverter(mapper));
                }))
                .webClientBuilder(WebClient.builder()
                        .clientConnector(new ReactorClientHttpConnector(HttpClient.create()
                                .responseTimeout(Duration.ofSeconds(60))))
                        .codecs(codecs -> {
                            codecs.defaultCodecs().jackson2JsonEncoder(new Jackson2JsonEncoder(mapper));
                            codecs.defaultCodecs().jackson2JsonDecoder(new Jackson2JsonDecoder(mapper));
                        })).build();
        return DeepSeekChatModel.builder().deepSeekApi(api).defaultOptions(DeepSeekChatOptions.builder()
                .model(MODEL).temperature(0.0).maxTokens(1200).internalToolExecutionEnabled(false).build()).build();
    }

    static Dataset dataset() throws IOException {
        var root = (com.fasterxml.jackson.databind.node.ObjectNode) MAPPER.readTree(datasetBytes());
        try (var input = new ClassPathResource("agent-evaluation/snapshot.expected").getInputStream()) {
            bindSnapshotFacts(root, input.readAllBytes());
        }
        Dataset dataset = MAPPER.treeToValue(root, Dataset.class);
        var ids = new HashSet<String>();
        for (CaseInput item : dataset.cases()) {
            if (!ids.add(item.id()) || item.turns().isEmpty() || item.referenceAnswer().isBlank()
                    || item.facts().isBlank() || item.replies().stream().anyMatch(reply ->
                    reply.turn() < 1 || reply.turn() > item.turns().size() || reply.result().isBlank())) {
                throw new IllegalArgumentException("评测题目重复或字段不完整：" + item.id());
            }
            if (item.answerRegexes().size() != item.turns().size()) {
                throw new IllegalArgumentException("每轮必须声明答案断言或 null：" + item.id());
            }
            item.answerRegexes().stream().filter(java.util.Objects::nonNull).forEach(Pattern::compile);
        }
        return dataset;
    }

    static void bindSnapshotFacts(com.fasterxml.jackson.databind.node.ObjectNode root, byte[] snapshot) {
        JsonNode reviewed = root.remove("snapshotSha256");
        if (reviewed == null || !reviewed.isTextual()) throw new IllegalStateException("题集缺少已复核快照摘要");
        String reviewedHash = reviewed.asText();
        byte[] normalized = new String(snapshot, java.nio.charset.StandardCharsets.UTF_8)
                .replace("\r\n", "\n").getBytes(java.nio.charset.StandardCharsets.UTF_8);
        try {
            String actualHash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(normalized));
            if (!actualHash.equals(reviewedHash)) {
                throw new IllegalStateException("数据库快照已变化，请复核参考答案、工具回包和断言后更新题集摘要");
            }
        } catch (java.security.NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
        var rows = new java.util.LinkedHashMap<String, List<String>>();
        for (String line : new String(normalized, java.nio.charset.StandardCharsets.UTF_8).lines().toList()) {
            int tab = line.indexOf('\t');
            if (tab <= 0) throw new IllegalStateException("快照行缺少标识或列");
            rows.computeIfAbsent(line.substring(0, tab), ignored -> new ArrayList<>())
                    .add(line.substring(tab + 1).replace("\t", " | "));
        }
        for (JsonNode node : root.path("cases")) {
            var item = (com.fasterxml.jackson.databind.node.ObjectNode) node;
            JsonNode keys = item.remove("snapshotKeys");
            if (keys == null) continue;
            StringBuilder facts = new StringBuilder(item.path("facts").asText());
            for (JsonNode key : keys) {
                List<String> evidence = rows.get(key.asText());
                if (evidence == null) throw new IllegalStateException("题目引用不存在的快照组：" + key.asText());
                evidence.forEach(row -> facts.append("\n").append(key.asText()).append(" | ").append(row));
            }
            item.put("facts", facts.toString());
        }
    }

    private static byte[] datasetBytes() throws IOException {
        try (var input = new ClassPathResource(RESOURCE).getInputStream()) {
            return input.readAllBytes();
        }
    }

    static List<CaseInput> select(List<CaseInput> all, String raw) {
        return RepresentativeAgentTraceIT.selectCaseIds(all.stream().map(CaseInput::id).toList(), raw).stream()
                .map(id -> all.stream().filter(item -> item.id().equals(id)).findFirst().orElseThrow()).toList();
    }

    static Path outputDirectory(String run) throws IOException {
        if (!run.matches("[A-Za-z0-9._-]+") || ".".equals(run) || run.contains("..")) {
            throw new IllegalArgumentException("run-id 不合法");
        }
        // Surefire 在当前模块下运行，直接使用该模块的构建目录。
        Path base = Path.of("target", "minimal-agent-evaluation").toAbsolutePath().normalize();
        Files.createDirectories(base);
        return Files.createDirectory(base.resolve(run));
    }

    private static long elapsed(long started) {
        return (System.nanoTime() - started) / 1_000_000;
    }

    private static void writeJson(Path path, Object value) throws IOException {
        MAPPER.writerWithDefaultPrettyPrinter().writeValue(path.toFile(), value);
    }

    static String report(List<ReviewedResult> results) {
        StringBuilder text = new StringBuilder("# Agent 评测（待校准）\n\n").append(BOUNDARY)
                .append("\n\n| 题目 | 回答断言 | 轨迹断言 | 耗时 ms | 模型 / 固定工具执行次数 | 输入 / 输出 Token | 工程门槛 |\n")
                .append("|---|---|---|---:|---|---|---|\n");
        for (ReviewedResult row : results) {
            CaseResult item = row.result();
            text.append("| ").append(item.id()).append(" | ")
                    .append(item.checks().outcomeFailures().isEmpty() ? "无断言失败" : "失败").append(" | ")
                    .append(item.checks().pathFailures().isEmpty() ? "无断言失败" : "失败").append(" | ")
                    .append(item.latencyMillis()).append(" | ").append(item.usage().modelCalls())
                    .append(" / ").append(item.toolCalls().size()).append(" | ")
                    .append(tokens(item.usage())).append(" | ").append(item.performance().status()).append(" |\n");
        }
        text.append("\nToken 缺失记为未知。固定工具执行次数包含 Java 重试。")
                .append("语义质量由人工复核，裁判分仅供参考。\n");
        for (ReviewedResult row : results) {
            CaseResult result = row.result();
            text.append("\n## ").append(result.id()).append("\n\n")
                    .append("参考答案：").append(result.referenceAnswer()).append("\n\n");
            result.turns().forEach(turn -> text.append("问题：").append(turn.question()).append("\n\n")
                    .append("回答：").append(turn.answer()).append("\n\n"));
            text.append("工程预算（每用户轮）：").append(result.performance().budget().maxTurnMillis())
                    .append(" ms，").append(result.performance().budget().maxTurnTokens())
                    .append(" Token。判定：").append(result.performance().status()).append(" ")
                    .append(String.join("；", result.performance().notes())).append("\n\n");
            text.append("客观判定：").append(result.checks().passed() ? "无断言失败" : result.checks()).append("\n\n")
                    .append("任务裁判：").append(judgeSummary(row.taskJudge())).append("\n\n")
                    .append("路径裁判：").append(judgeSummary(row.pathJudge())).append("\n\n")
                    .append("人工任务分：待填　人工路径分：待填　结论与理由：待填\n");
        }
        return text.toString();
    }

    private static String judgeSummary(JudgeResult result) {
        if (result == null) return "未评分";
        if (result.error() != null) return "裁判失败（" + result.error() + "）";
        return result.verdict().score() + "/2，" + result.verdict().reason()
                + "。输入 / 输出 Token：" + tokens(result.usage());
    }

    private static String tokens(UsageSummary usage) {
        return usage.inputTokens() == null ? "未知" : usage.inputTokens() + " / " + usage.outputTokens();
    }

    record Dataset(String version, String status, List<CaseInput> cases) { }
    record CaseInput(String id, String set, long roleId, long userId, Long merchantId, List<String> turns, String referenceAnswer, String facts,
                     List<Reply> replies, List<String> sequentialTools, List<String> singleRequestTools,
                     List<String> answerRegexes, List<String> forbiddenAnswerText, List<String> forbiddenVisibleTools,
                     Boolean expectNoToolCall, List<String> forbiddenTools, AnalysisDatabase.Plan analysis) {
        /** 无权限、缺参数、写操作三类题，正确路径就是一次工具都不调。 */
        boolean forbidsToolCall() {
            return Boolean.TRUE.equals(expectNoToolCall);
        }
    }
    record Reply(int turn, String tool, Map<String, JsonNode> args, String result, Integer errorCode,
                 Boolean required) {
        /** 未声明时视为必需；声明为 false 的回包只提供返回值，不强制模型必须走这条路。 */
        boolean isRequired() {
            return required == null || required;
        }
    }
    record ToolCall(int turn, String tool, String arguments, boolean matchedFixture,
                    String returnValue, Integer errorCode, String errorMessage) { }
    record TurnResult(String question, String answer, long latencyMillis, UsageSummary usage) { }
    record Counters(int calls, int unknown, long input, long output) {
        static final Counters ZERO = new Counters(0, 0, 0, 0);

        UsageSummary since(Counters before) {
            int count = calls - before.calls;
            int missing = unknown - before.unknown;
            boolean complete = count > 0 && missing == 0;
            return new UsageSummary(count, complete ? input - before.input : null,
                    complete ? output - before.output : null, missing);
        }
    }

    /** 回归用的初始预算可在运行时覆盖；Token 作为成本代理，裁判开销单列。 */
    record Budget(long maxTurnMillis, long maxTurnTokens) {
        Budget {
            if (maxTurnMillis <= 0 || maxTurnTokens <= 0) throw new IllegalArgumentException("预算必须为正数");
        }

        static Budget configured() {
            return new Budget(Long.parseLong(System.getProperty("minimal.agent.max-turn-ms", "15000")),
                    Long.parseLong(System.getProperty("minimal.agent.max-turn-tokens", "30000")));
        }

        Performance evaluate(List<TurnResult> turns, int expected) {
            boolean exceeded = false;
            List<String> notes = new ArrayList<>();
            if (turns.size() != expected) notes.add("未获得全部用户轮次");
            for (int i = 0; i < turns.size(); i++) {
                TurnResult turn = turns.get(i);
                String label = "第 " + (i + 1) + " 轮";
                if (turn.latencyMillis() > maxTurnMillis) {
                    notes.add(label + "超过延迟预算");
                    exceeded = true;
                }
                UsageSummary usage = turn.usage();
                if (usage.inputTokens() == null || usage.outputTokens() == null) {
                    notes.add(label + "用量未知");
                } else if (usage.inputTokens() + usage.outputTokens() > maxTurnTokens) {
                    notes.add(label + "超过 Token 预算");
                    exceeded = true;
                }
            }
            return new Performance(this, exceeded ? "FAIL" : notes.isEmpty() ? "PASS" : "INCOMPLETE", List.copyOf(notes));
        }
    }

    record Performance(Budget budget, String status, List<String> notes) { }
    record UsageSummary(int modelCalls, Long inputTokens, Long outputTokens, int unknownUsageCalls) { }
    record Checks(List<String> outcomeFailures, List<String> pathFailures) {
        boolean passed() {
            return outcomeFailures.isEmpty() && pathFailures.isEmpty();
        }
    }
    record HumanReview(String status, Integer taskScore, Integer pathScore, String reason) { }
    record CaseResult(String id, String set, long roleId, String referenceAnswer, String facts, List<TurnResult> turns,
                      List<ToolCall> toolCalls, AiDiagnosticTrace.Trace trace, long latencyMillis, UsageSummary usage,
                      Performance performance, String failure, Checks checks, HumanReview humanReview) { }
    record JudgeResult(MinimalAgentJudge.Verdict verdict, UsageSummary usage, String error) { }
    record ReviewedResult(CaseResult result, JudgeResult taskJudge, JudgeResult pathJudge) { }
}
