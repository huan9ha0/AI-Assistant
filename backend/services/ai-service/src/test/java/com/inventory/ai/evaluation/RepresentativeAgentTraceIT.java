package com.inventory.ai.evaluation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.inventory.ai.AiServiceApplication;
import com.inventory.ai.diagnostics.AiDiagnosticTrace;
import com.inventory.ai.diagnostics.LangfuseTraceExporter;
import com.inventory.ai.dto.AiChatRequestDTO;
import com.inventory.ai.service.AiChatService;
import com.inventory.common.UserContext;
import com.inventory.common.exception.BusinessException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.ai.tool.metadata.ToolMetadata;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 代表性真实模型追踪入口。
 *
 * <p>默认关闭。它复用正式 Agent 循环、系统提示词与工具 Schema，但把工具结果替换为归档制度片段或固定业务事实，
 * 因此不读取真实业务数据、不创建单据，也不产生评分指标。</p>
 */
@SpringBootTest(classes = AiServiceApplication.class)
@Import(RepresentativeAgentTraceIT.FixedToolConfiguration.class)
@EnabledIfSystemProperty(named = "representative.trace.enabled", matches = "true")
class RepresentativeAgentTraceIT {

    private static final String ARCHIVED_CASES = "rag-evaluation/results/regression-20261006/current-50-v2/cases.jsonl";
    private static final AtomicReference<Fixture> CURRENT = new AtomicReference<>();

    @org.springframework.beans.factory.annotation.Autowired private AiChatService aiChatService;
    @org.springframework.beans.factory.annotation.Autowired private ObjectMapper objectMapper;
    @org.springframework.beans.factory.annotation.Autowired private LangfuseTraceExporter traceExporter;
    /** 防止自动画像读取、搜索或写入真实长期记忆。 */

    @AfterEach
    void clearContext() {
        CURRENT.set(null);
        UserContext.clear();
    }

    @Test
    void traceRepresentativeCases() throws Exception {
        assertTrue(traceExporter.isConfigured(), "代表性 trace 要求已配置 Langfuse");
        Map<String, String> archivedEvidence = archivedEvidence();
        List<Fixture> candidates = List.of(
                Fixture.archived("Q37", "源库总量20但可用只有3，能调5件吗？锁定货也在仓里啊。", 2L,
                        archivedEvidence.get("Q37")),
                Fixture.inventory("R01", "查询测试商品甲在测试东仓的当前可用库存。", 2L),
                Fixture.archived("R02", "请核实测试商品甲在测试东仓能否调拨5件，并说明依据。", 2L,
                        archivedEvidence.get("Q37")),
                Fixture.archived("Q13", "盘点时系统写100，实盘95，盘点后系统一直没变。这是不是没有盘点差异？", 1L,
                        archivedEvidence.get("Q13")),
                Fixture.unavailable("R03", "查询测试商品甲在测试东仓的实时可用库存。", 2L),
                Fixture.parameterCorrection("R04", "请核实当前库存。", 2L)
        );
        String selected = System.getProperty("representative.trace.case-ids", "");
        List<String> ids = selectCaseIds(candidates.stream().map(Fixture::id).toList(), selected);
        List<Fixture> fixtures = candidates.stream().filter(fixture -> ids.contains(fixture.id())).toList();
        Path output = outputDirectory();
        Files.createDirectories(output);
        List<CaseResult> results = new ArrayList<>();
        try {
            for (Fixture fixture : fixtures) {
                CaseResult result = execute(fixture);
                append(output.resolve("cases.jsonl"), result);
                results.add(result);
            }
        } finally {
            Files.writeString(output.resolve("report.md"), renderReport(ids, results), StandardCharsets.UTF_8);
        }
        write(output.resolve("metadata.json"), Map.of(
                "purpose", "代表性调用链诊断，不计算质量指标",
                "model", "应用配置的 DeepSeek 原生模型",
                "businessData", "所有业务工具均为固定返回或固定故障",
                "knowledge", "Q13、Q37及R02 使用归档 firstTop4，其余仅固定测试说明",
                "createdAt", Instant.now().toString(),
                "caseIds", fixtures.stream().map(Fixture::id).toList(),
                "note", "查看每题 trace 的工具选择、失败反馈、模型往返和最终答复；不将少量样例视为全面质量结论"
        ));
        assertTrue(results.size() == fixtures.size(), "每个固定样例都应产生一条诊断记录");
        assertTrue(results.stream().noneMatch(RepresentativeAgentTraceIT::executionFailed),
                "存在执行失败，查看 report.md；运行成功的回答仍须人工复核");
    }

    /** 选择错误必须显式失败，不能默默漏跑拼错或重复的题目。 */
    static List<String> selectCaseIds(List<String> available, String selected) {
        if (selected == null || selected.isEmpty()) return available;
        List<String> ids = Arrays.stream(selected.split(",", -1)).map(String::trim).toList();
        if (ids.stream().anyMatch(id -> id.isEmpty() || !available.contains(id))
                || ids.stream().distinct().count() != ids.size()) {
            throw new IllegalArgumentException("题目编号为空、重复或不存在：" + selected);
        }
        return ids;
    }

    /** 离线报告不评分；有回答仅表示执行完成，不能包装成质量通过。 */
    static String renderReport(List<String> expected, List<CaseResult> results) {
        StringBuilder text = new StringBuilder("# 轻量 Agent 评测\n\n")
                .append("已记录 ").append(results.size()).append(" / ").append(expected.size()).append(" 题。\n\n")
                .append("固定业务结果及归档制度证据，不读取真实业务数据。运行完成不代表回答正确；未复核的回答不得计为通过。\n\n")
                .append("| 题目 | 状态 | 模型 / 工具执行次数 | 总耗时（秒） | trace |\n|---|---|---|---|---|\n");
        for (String id : expected) {
            CaseResult item = results.stream().filter(result -> result.caseId().equals(id)).findFirst().orElse(null);
            if (item == null) {
                text.append("| ").append(cell(id)).append(" | 未完成 | — | — | — |\n");
                continue;
            }
            long retries = item.trace() == null ? 0 : item.trace().events().stream()
                    .filter(event -> "agent.tool.retry".equals(event.type())).count();
            text.append("| ").append(cell(id)).append(" | ")
                    .append(executionFailed(item) ? "执行失败" : "待人工复核").append(" | ")
                    .append(item.modelCalls()).append(" / ").append(item.toolResults() + retries).append(" | ")
                    .append(String.format(java.util.Locale.ROOT, "%.2f", item.elapsedMillis() / 1000.0)).append(" | ")
                    .append(item.traceUrl() == null || item.traceUrl().isBlank() ? "未配置"
                            : "[查看](" + item.traceUrl() + ")").append(" |\n");
        }
        text.append("\n工具次数含 Java 额外重试，不含被拦截的调用。耗时不含真实业务查询与裁判调用；固定证据不能用于计算检索 Hit、Recall。trace 链接不等于已确认导出成功。\n\n")
                .append("人工复核：结论/计算是否正确、权限是否混淆、证据是否支持结论、是否回答了未问内容。结果记为通过或不通过，填写原因；默认保持待复核。\n");
        for (CaseResult item : results) {
            text.append("\n## ").append(cell(item.caseId())).append("\n\n问题：").append(cell(item.question()))
                    .append("\n\n答复：").append(cell(item.answer())).append("\n\n执行错误：")
                    .append(cell(item.failure())).append("\n\n复核结论：待填写\n\n原因：待填写\n");
        }
        return text.toString();
    }

    private static boolean executionFailed(CaseResult item) {
        return item.failure() != null || item.answer() == null || item.answer().isBlank();
    }

    private static String cell(String value) {
        return value == null || value.isBlank() ? "无" : value.replace("<", "&lt;").replace(">", "&gt;")
                .replace("|", "\\|").replace("\r", "").replace("\n", "<br>");
    }

    /** 每题独立身份和会话，trace 快照先落盘再异步投递 Langfuse。 */
    private CaseResult execute(Fixture fixture) throws IOException {
        CURRENT.set(fixture);
        String conversationId = "representative-" + fixture.id().toLowerCase() + "-" + UUID.randomUUID();
        long started = System.nanoTime();
        String answer = null;
        String failure = null;
        AiDiagnosticTrace.Trace snapshot;
        try (AiDiagnosticTrace.Session session = AiDiagnosticTrace.open("代表性验证-" + fixture.id())) {
            UserContext.setUserId(8_700_000_000L + Math.abs(fixture.id().hashCode()));
            UserContext.setMerchantId(1L);
            UserContext.setRoleId(fixture.roleId());
            session.record("representative.case", Map.of("caseId", fixture.id(), "question", fixture.question(),
                    "roleId", fixture.roleId(), "dataBoundary", "固定工具结果，不读取真实业务数据"));
            try {
                answer = aiChatService.chat(new AiChatRequestDTO(fixture.question(), conversationId, "MESSAGE", null, null), null, null).answer();
                session.record("diagnostic.answer", Map.of("answer", answer == null ? "" : answer));
            } catch (RuntimeException exception) {
                failure = safeError(exception);
                session.record("diagnostic.failure", Map.of("errorType", exception.getClass().getSimpleName(), "error", failure));
            } finally {
                try {
                    aiChatService.clearConversation(conversationId);
                } catch (RuntimeException ignored) {
                    // 清理失败不影响本次固定样例的诊断结果。
                }
                UserContext.clear();
            }
            snapshot = session.snapshot();
        } finally {
            CURRENT.set(null);
        }
        traceExporter.export(snapshot);
        return new CaseResult(fixture.id(), fixture.question(), fixture.roleId(), answer, failure,
                elapsed(started), fixture.inventoryAttempts().get(), eventCount(snapshot, "model.request"),
                eventCount(snapshot, "agent.tool.request"), eventCount(snapshot, "agent.tool.result"),
                eventCount(snapshot, "agent.tool.skipped"), snapshot.traceId(), traceExporter.traceUrl(snapshot.traceId()), snapshot);
    }

    private Map<String, String> archivedEvidence() throws IOException {
        Map<String, String> evidence = new LinkedHashMap<>();
        try (var input = new ClassPathResource(ARCHIVED_CASES).getInputStream()) {
            for (String line : new String(input.readAllBytes(), StandardCharsets.UTF_8).split("\\R")) {
                if (line.isBlank()) continue;
                JsonNode node = objectMapper.readTree(line);
                String id = node.path("caseId").asText();
                if (!"Q13".equals(id) && !"Q37".equals(id)) continue;
                StringBuilder text = new StringBuilder("归档制度候选证据（仅选择直接支持当前问题的片段）：");
                for (JsonNode item : node.path("firstTop4")) {
                    String content = item.path("content").asText("").trim();
                    if (!content.isBlank()) text.append("\n- ").append(content);
                }
                evidence.put(id, text.toString());
            }
        }
        if (evidence.size() != 2) throw new IllegalStateException("归档 firstTop4 不完整");
        return evidence;
    }

    private Path outputDirectory() {
        String runId = System.getProperty("representative.trace.run-id", Instant.now().toString().replace(':', '-'));
        if (!runId.matches("[A-Za-z0-9._-]+")) throw new IllegalArgumentException("runId 仅允许字母、数字、点、下划线和横线");
        Path root = Path.of(System.getProperty("representative.trace.repo-root", ".")).toAbsolutePath().normalize();
        Path output = root.resolve(System.getProperty("representative.trace.output-dir",
                "backend/services/ai-service/target/representative-agent-trace")).resolve(runId).normalize();
        if (!output.startsWith(root)) throw new IllegalArgumentException("trace 输出必须位于仓库内");
        if (Files.exists(output)) throw new IllegalStateException("拒绝覆盖已有 trace：" + output);
        return output;
    }

    private void append(Path path, Object value) throws IOException {
        Files.writeString(path, objectMapper.writeValueAsString(value) + System.lineSeparator(), StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }

    private void write(Path path, Object value) throws IOException {
        Files.writeString(path, objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(value), StandardCharsets.UTF_8);
    }

    private int eventCount(AiDiagnosticTrace.Trace trace, String type) {
        return (int) trace.events().stream().filter(event -> type.equals(event.type())).count();
    }

    private long elapsed(long started) {
        return (System.nanoTime() - started) / 1_000_000;
    }

    private String safeError(RuntimeException exception) {
        String text = String.valueOf(exception.getMessage()).replaceAll("(?i)(bearer|api[-_]?key|token)\\s+[^\\s,;]+", "$1 ***");
        return exception.getClass().getSimpleName() + ": " + text.substring(0, Math.min(300, text.length()));
    }

    /** 仅包装 mainAgentTools，完整工具定义仍来自生产 Bean。 */
    @TestConfiguration(proxyBeanMethods = false)
    static class FixedToolConfiguration {
        @Bean
        static BeanPostProcessor representativeToolGuard() {
            return new BeanPostProcessor() {
                @Override
                public Object postProcessAfterInitialization(Object bean, String beanName) {
                    if (!"mainAgentTools".equals(beanName) || !(bean instanceof ToolCallbackProvider provider)) return bean;
                    return (ToolCallbackProvider) () -> Arrays.stream(provider.getToolCallbacks()).map(FixedToolConfiguration::wrap)
                            .toArray(ToolCallback[]::new);
                }
            };
        }

        private static ToolCallback wrap(ToolCallback delegate) {
            return new ToolCallback() {
                @Override public ToolDefinition getToolDefinition() { return delegate.getToolDefinition(); }
                @Override public ToolMetadata getToolMetadata() { return delegate.getToolMetadata(); }

                @Override public String call(String arguments) {
                    Fixture fixture = CURRENT.get();
                    if (fixture == null) throw new IllegalStateException("代表性验证缺少固定样例上下文");
                    String name = getToolDefinition().name();
                    if ("search_knowledge".equals(name)) return fixture.evidence();
                    if ("query_inventory".equals(name)) return fixture.inventoryResult(arguments);
                    throw new IllegalStateException("固定测试未提供工具 " + name + " 的业务数据");
                }
            };
        }
    }

    private static final class Fixture {
        private final String id;
        private final String question;
        private final Long roleId;
        private final String evidence;
        private final Mode mode;
        private final AtomicInteger inventoryAttempts = new AtomicInteger();

        private Fixture(String id, String question, Long roleId, String evidence, Mode mode) {
            this.id = id;
            this.question = question;
            this.roleId = roleId;
            this.evidence = evidence;
            this.mode = mode;
        }

        private static Fixture archived(String id, String question, Long roleId, String evidence) {
            return new Fixture(id, question, roleId, evidence, Mode.ARCHIVED);
        }

        private static Fixture inventory(String id, String question, Long roleId) {
            return new Fixture(id, question, roleId,
                    "固定测试说明：这是要求核实当前业务事实的请求；只有库存查询结果能确认当前数量。", Mode.INVENTORY);
        }

        private static Fixture unavailable(String id, String question, Long roleId) {
            return new Fixture(id, question, roleId,
                    "固定测试说明：这是要求核实当前业务事实的请求；只有库存查询结果能确认当前数量。", Mode.UNAVAILABLE);
        }

        private static Fixture parameterCorrection(String id, String question, Long roleId) {
            return new Fixture(id, question, roleId,
                    "固定测试说明：当前库存必须通过库存查询核实；参数错误后只能按错误提示补足商品关键词。", Mode.PARAMETER_CORRECTION);
        }

        private String inventoryResult(String arguments) {
            int attempt = inventoryAttempts.incrementAndGet();
            if (mode == Mode.UNAVAILABLE) {
                throw new BusinessException(503, "固定服务不可用");
            }
            if (mode == Mode.PARAMETER_CORRECTION) {
                if (attempt == 1) {
                    throw new BusinessException(400, "库存查询缺少精确商品关键词；请使用“测试商品甲”作为 keyword，不要猜测其他参数");
                }
                if (arguments == null || !arguments.contains("测试商品甲")) {
                    throw new BusinessException(400, "仍缺少有效商品关键词；请使用上一条错误明确给出的“测试商品甲”");
                }
            }
            return "固定实时库存：测试商品甲，测试东仓；库存总量20件，锁定量3件，可用量17件。";
        }

        private String id() { return id; }
        private String question() { return question; }
        private Long roleId() { return roleId; }
        private String evidence() { return evidence; }
        private AtomicInteger inventoryAttempts() { return inventoryAttempts; }

        private enum Mode { ARCHIVED, INVENTORY, UNAVAILABLE, PARAMETER_CORRECTION }
    }

    /** 不评分；只保留实际调用、耗时、最终答复和 Langfuse trace 地址供人工检查。 */
    record CaseResult(String caseId, String question, Long roleId, String answer, String failure,
                              long elapsedMillis, int inventoryAttempts, int modelCalls, int toolRequests,
                              int toolResults, int skippedTools, String traceId, String traceUrl,
                              AiDiagnosticTrace.Trace trace) { }
}
