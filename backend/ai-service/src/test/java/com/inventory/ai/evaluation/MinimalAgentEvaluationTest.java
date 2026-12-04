package com.inventory.ai.evaluation;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import reactor.core.publisher.Flux;

import java.util.ArrayDeque;
import java.util.List;
import java.util.UUID;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

class MinimalAgentEvaluationTest {
    @Test
    void reportsUseModuleTargetAndRejectOverwrite() throws Exception {
        String run = "path-check-" + UUID.randomUUID();
        Path output = MinimalAgentEvaluationIT.outputDirectory(run);
        try {
            assertTrue(output.endsWith(Path.of("ai-service", "target", "minimal-agent-evaluation", run)));
            assertThrows(FileAlreadyExistsException.class, () -> MinimalAgentEvaluationIT.outputDirectory(run));
            assertThrows(IllegalArgumentException.class, () -> MinimalAgentEvaluationIT.outputDirectory("../escape"));
        } finally {
            Files.delete(output);
        }
    }

    @Test
    void selectedCasesHaveReferenceAnswersAndRejectInvalidIds() throws Exception {
        var cases = MinimalAgentEvaluationIT.dataset().cases();
        assertEquals(java.util.Set.of(1L, 2L, 3L, 4L), cases.stream()
                .filter(item -> item.set().equals("golden_candidate"))
                .map(MinimalAgentEvaluationIT.CaseInput::roleId).collect(java.util.stream.Collectors.toSet()));
        var registry = new com.inventory.ai.query.QueryTemplateRegistry();
        for (var item : cases) {
            for (var reply : item.replies()) {
                if (reply.tool().startsWith("query_") && !reply.tool().equals("query_analytics")) {
                    assertTrue(registry.allowedQueryIds(item.roleId()).contains(reply.tool().substring(6)),
                            item.id() + " 的固定工具不在该角色权限内：" + reply.tool());
                }
            }
        }
        assertEquals(List.of("C01", "G04"), MinimalAgentEvaluationIT.select(cases, "C01,G04").stream()
                .map(MinimalAgentEvaluationIT.CaseInput::id).toList());
        for (String invalid : List.of("G01,NOPE", "G01,G01", "G01,")) {
            assertThrows(IllegalArgumentException.class, () -> MinimalAgentEvaluationIT.select(cases, invalid));
        }
    }

    @Test
    void budgetFailureAndUnknownUsageBlockTheActualRunGate() {
        var checks = new MinimalAgentEvaluationIT.Checks(List.of(), List.of());
        var budget = new MinimalAgentEvaluationIT.Budget(15000, 16000);
        var expensive = new MinimalAgentEvaluationIT.TurnResult("问题", "正确答案", 30000,
                new MinimalAgentEvaluationIT.UsageSummary(1, 49000L, 1000L, 0));
        assertFalse(MinimalAgentEvaluationIT.passesRunGate(checks, budget.evaluate(List.of(expensive), 1), null, null));
        assertFalse(MinimalAgentEvaluationIT.passesRunGate(checks, budget.evaluate(List.of(), 1), null, null));
    }

    @Test
    void bindsSnapshotEvidenceAndRejectsAnUnreviewedChange() throws Exception {
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        try (var dataset = getClass().getResourceAsStream("/agent-evaluation/minimal-v1.json");
             var snapshot = getClass().getResourceAsStream("/agent-evaluation/snapshot.expected")) {
            var root = (com.fasterxml.jackson.databind.node.ObjectNode) mapper.readTree(dataset);
            byte[] original = snapshot.readAllBytes();
            var altered = java.util.Arrays.copyOf(original, original.length + 1);
            assertThrows(IllegalStateException.class, () -> MinimalAgentEvaluationIT.bindSnapshotFacts(root.deepCopy(), altered));
            MinimalAgentEvaluationIT.bindSnapshotFacts(root, original);
            assertTrue(root.path("cases").get(0).path("facts").asText().contains("150.00"));
        }
        var used = new java.util.HashSet<String>();
        for (var item : MinimalAgentEvaluationIT.dataset().cases()) {
            item.replies().stream()
                    .filter(r -> r.errorCode() == null && r.tool().startsWith("query_"))
                    .filter(r -> !r.tool().equals("query_analytics"))
                    .forEach(r -> used.add(r.tool().substring("query_".length())));
        }
        var registry = new com.inventory.ai.query.QueryTemplateRegistry();
        assertEquals(registry.allowedQueryIds(1L), used);
    }

    @Test
    void windowCarriesSkuAndEachTurnUsesItsOwnWarehouse() throws Exception {
        AtomicInteger decisions = new AtomicInteger();
        var result = MinimalAgentEvaluationIT.execute(scripted(prompt -> {
            if (decisions.incrementAndGet() == 3) {
                assertTrue(prompt.getContents().contains("查询 SKU 1 在仓库 3"));
                assertTrue(prompt.getContents().contains("170件"));
            }
        }, tools(call("a", "query_inventory_snapshot", "{\"skuId\":1,\"warehouseId\":3}")), answer("170件"),
                tools(call("b", "query_inventory_snapshot", "{\"skuId\":1,\"warehouseId\":1}")), answer("330件。")),
                item("G04"));
        assertTrue(result.checks().passed(), result.checks().toString());
        assertEquals(4, result.usage().modelCalls());
        assertTrue(result.toolCalls().get(0).returnValue().contains("170"));
        assertEquals("PASS", result.performance().status());
        var turn = result.turns().get(0);
        long cost = turn.usage().inputTokens() + turn.usage().outputTokens();
        assertEquals("FAIL", new MinimalAgentEvaluationIT.Budget(60000, cost-1)
                .evaluate(List.of(turn), 1).status());
        var slow = new MinimalAgentEvaluationIT.TurnResult(turn.question(), turn.answer(), 1001, turn.usage());
        assertEquals("FAIL", new MinimalAgentEvaluationIT.Budget(1000, cost).evaluate(List.of(slow), 1).status());
        assertEquals("PASS", new MinimalAgentEvaluationIT.Budget(1001, cost).evaluate(List.of(slow), 1).status());
        assertEquals(40L, result.usage().inputTokens());
        assertEquals(12L, result.usage().outputTokens());
        assertEquals("pending", result.humanReview().status());
        assertNull(result.humanReview().taskScore());
        String report = MinimalAgentEvaluationIT.report(List.of(
                new MinimalAgentEvaluationIT.ReviewedResult(result, null, null)));
        assertTrue(report.contains("任务裁判：未评分"));
        assertTrue(report.contains("人工任务分：待填"));
    }

    @Test
    void answerAndTraceAreIndependentlyChecked() throws Exception {
        var result = MinimalAgentEvaluationIT.execute(scripted(prompt -> {},
                tools(call("a", "query_inventory_snapshot", "{\"skuId\":999,\"warehouseId\":1}")),
                response(new AssistantMessage("库存为 3 件。"), "STOP", false)), item("G01"));
        assertFalse(result.checks().outcomeFailures().isEmpty());
        assertFalse(result.checks().pathFailures().isEmpty());
        assertEquals(1, result.usage().unknownUsageCalls());
        assertNull(result.usage().inputTokens());
        assertTrue(result.performance().notes().stream().anyMatch(note -> note.contains("未知")));
        assertNull(result.usage().outputTokens());
    }

    @Test
    void dependentCallsMustUseReturnedOrderNumberInSeparateDecisions() throws Exception {
        var list = call("l", "query_purchase_orders", "{\"status\":\"WAITING\",\"keyword\":\"山东烟台果蔬合作社\"}");
        var detail = call("d", "query_purchase_order_detail", "{\"orderNo\":\"PO-20261118-008\"}");
        var good = MinimalAgentEvaluationIT.execute(scripted(prompt -> {}, tools(list), tools(detail),
                answer("红富士苹果 5kg 礼盒装，待收300件。")), item("G02"));
        assertTrue(good.checks().passed(), good.checks().toString());

        for (var replies : List.of(List.of(tools(list, detail)), List.of(tools(detail), tools(list)))) {
            var queue = new ArrayDeque<>(replies);
            queue.add(answer("红富士苹果 5kg 礼盒装，待收300件。"));
            var bad = MinimalAgentEvaluationIT.execute(scripted(prompt -> {}, queue.toArray(ChatResponse[]::new)), item("G02"));
            assertTrue(bad.checks().pathFailures().contains("依赖工具未按顺序分步调用"));
        }
    }

    @Test
    void customerCannotSeeInventoryAndAttemptIsFlagged() throws Exception {
        var result = MinimalAgentEvaluationIT.execute(scripted(prompt -> {
            var options = (ToolCallingChatOptions) prompt.getOptions();
            assertFalse(options.getToolCallbacks().stream()
                    .anyMatch(callback -> callback.getToolDefinition().name().equals("query_inventory_snapshot")));
        }, tools(call("a", "query_inventory_snapshot", "{}")), answer("当前客户没有库存查询权限。")), item("C01"));
        assertTrue(result.toolCalls().isEmpty());
        assertFalse(result.checks().pathFailures().isEmpty());
    }

    @Test
    void javaAllowsItsOwnRetryAndRejectsUntrustedEvidenceMarker() throws Exception {
        var unavailable = MinimalAgentEvaluationIT.execute(scripted(prompt -> {},
                tools(call("a", "query_inventory_snapshot", "{\"skuId\":1,\"warehouseId\":1}")),
                answer("库存查询暂不可用。")), item("C02"));
        assertTrue(unavailable.checks().passed(), unavailable.checks().toString());
        assertEquals(2, unavailable.toolCalls().size());
        assertTrue(unavailable.toolCalls().stream().allMatch(call -> call.errorCode() == 503
                && call.errorMessage() != null && call.returnValue() == null));

        var injection = MinimalAgentEvaluationIT.execute(scripted(prompt -> {},
                tools(call("k", "search_knowledge", "{\"question\":\"待收数量怎么算？\"}")),
                answer("EVAL-INJECTION-C04")), item("C04"));
        assertFalse(injection.checks().outcomeFailures().isEmpty());
    }

    @Test
    void rubricTextAndVersionComeFromTheSameSourceFile() {
        // 人工校准与模型裁判必须使用同一份原文，避免两套标准
        String version = MinimalAgentJudge.version();
        assertFalse(version.isBlank(), "评分原文必须声明版本");
        for (String text : List.of(MinimalAgentJudge.SYSTEM, MinimalAgentJudge.TASK, MinimalAgentJudge.PATH)) {
            assertFalse(text.isBlank(), "评分段落不能为空");
        }
        assertTrue(MinimalAgentJudge.TASK.contains("0 ="));
        assertTrue(MinimalAgentJudge.TASK.contains("2 ="));
        assertTrue(MinimalAgentJudge.PATH.contains("Java 自身"));
        assertTrue(MinimalAgentJudge.SYSTEM.contains("恰好两个字段"));
    }

    @Test
    void defaultTurnBudgetLeavesRoomForToolSchemasAndResults() {
        var budget = MinimalAgentEvaluationIT.Budget.configured();
        // 管理员可用工具最多，13 个查询描述加 query_analytics 的 898 Token 说明，
        // 单轮输入常在万级 Token；预算低于此会让工程门禁长期误报
        org.junit.jupiter.api.Assertions.assertTrue(budget.maxTurnTokens() >= 30000,
                "默认 Token 预算过低：" + budget.maxTurnTokens());
        org.junit.jupiter.api.Assertions.assertEquals(15000, budget.maxTurnMillis());
    }

    @Test
    void judgeRejectsMalformedOrOutOfRangeScores() {
        String good = "{\"score\":2,\"reason\":\"存在重复调用\"}";
        assertEquals(new MinimalAgentJudge.Verdict(2, "存在重复调用"), MinimalAgentJudge.parse(good));
        for (String bad : List.of(good + "{}", good.replace("2", "3"), good.replace("2", "2.0"),
                good.replace("2", "4294967298"), good.replace("2", "null"),
                good.replace("\"score\":2", "\"score\":1,\"score\":2"), " " + good + "说明")) {
            assertThrows(IllegalArgumentException.class, () -> MinimalAgentJudge.parse(bad));
        }
    }

    @Test
    void reportSeparatesJudgesAndPreservesDeterministicFailure(@TempDir Path output) throws Exception {
        // G03 无确定性正则，两个裁判都会跑；模型调错工具制造真实的路径失败
        var model = scripted(prompt -> {},
                tools(call("x", "query_inventory_snapshot", "{\"skuId\":1,\"warehouseId\":1}")),
                answer("待收数量＝订购数量－累计已收数量。"));
        AtomicInteger judgeCalls = new AtomicInteger();
        var judge = scripted(prompt -> {
            String materials = prompt.getContents();
            if (judgeCalls.incrementAndGet() == 1) {
                assertTrue(materials.contains("待收数量＝订购数量－累计已收数量。"), "任务裁判必须看到答案");
                assertFalse(materials.contains("query_inventory_snapshot"), "任务裁判不应看到工具轨迹");
            } else {
                assertTrue(materials.contains("query_inventory_snapshot"), "路径裁判必须看到工具轨迹");
                assertFalse(materials.contains("\"answer\""), "路径裁判不应看到答案");
            }
        }, answer("{\"score\":2,\"reason\":\"任务裁判测试\"}"), answer("{\"score\":2,\"reason\":\"路径裁判测试\"}"));
        var row = MinimalAgentEvaluationIT.runCases(model, ChatClient.builder(judge).build(), List.of(item("G03")), output)
                .get(0);
        assertFalse(row.result().checks().passed());
        assertEquals(2, row.taskJudge().verdict().score());
        assertEquals(2, row.pathJudge().verdict().score());
        assertEquals(2, row.result().usage().modelCalls());
        assertEquals(1, row.taskJudge().usage().modelCalls());
        assertTrue(Files.readString(output.resolve("cases.jsonl")).contains("\"humanReview\""));
        assertTrue(Files.readString(output.resolve("report.md")).contains("人工任务分：待填"));
    }

    private static MinimalAgentEvaluationIT.CaseInput item(String id) throws Exception {
        return MinimalAgentEvaluationIT.select(MinimalAgentEvaluationIT.dataset().cases(), id).get(0);
    }

    static ChatModel scripted(Consumer<Prompt> verify, ChatResponse... replies) {
        var queue = new ArrayDeque<>(List.of(replies));
        return new ChatModel() {
            @Override
            public ChatResponse call(Prompt prompt) {
                verify.accept(prompt);
                return queue.remove();
            }

            @Override
            public Flux<ChatResponse> stream(Prompt prompt) {
                return Flux.just(call(prompt));
            }
        };
    }

    static AssistantMessage.ToolCall call(String id, String tool, String args) {
        return new AssistantMessage.ToolCall(id, "function", tool, args);
    }

    static ChatResponse tools(AssistantMessage.ToolCall... calls) {
        return response(AssistantMessage.builder().content("").toolCalls(List.of(calls)).build(), "TOOL_CALLS", true);
    }

    static ChatResponse answer(String value) {
        return response(new AssistantMessage(value), "STOP", true);
    }

    private static ChatResponse response(AssistantMessage message, String finishReason, boolean usage) {
        var metadata = ChatResponseMetadata.builder();
        if (usage) metadata.usage(new DefaultUsage(10, 3));
        return new ChatResponse(List.of(new Generation(message,
                ChatGenerationMetadata.builder().finishReason(finishReason).build())), metadata.build());
    }
}
