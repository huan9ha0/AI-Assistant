package com.inventory.ai.evaluation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.inventory.ai.AiServiceApplication;
import com.inventory.ai.dto.AiChatRequestDTO;
import com.inventory.ai.rag.KnowledgeRetrievalResult;
import com.inventory.ai.rag.KnowledgeSearchProperties;
import com.inventory.ai.service.AiChatService;
import com.inventory.ai.service.KnowledgeService;
import com.inventory.common.UserContext;
import lombok.Data;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.invocation.InvocationOnMock;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.deepseek.DeepSeekChatOptions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.fail;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

/**
 * 独立困难集评测入口。
 *
 * <p>题目由 Codex 按用户场景编写，不从待评估切片反向生成。该类仅在显式开启后访问外部模型，
 * 并记录主 Agent 本轮实际调用知识工具返回的证据。</p>
 */
@SpringBootTest(classes = AiServiceApplication.class)
class RagChallengeIT {

    @Autowired private AiChatService aiChatService;
    @Autowired @Qualifier("deepSeekChatModel") private ChatModel deepSeekChatModel;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private Environment environment;
    @Autowired private KnowledgeSearchProperties searchProperties;
    @MockitoSpyBean private KnowledgeService knowledgeService;

    @AfterEach
    void clearIdentity() {
        UserContext.clear();
    }

    @Test
    void executeChallenge() throws Exception {
        assumeTrue(Boolean.parseBoolean(System.getProperty("rag.challenge.enabled", "false")),
                "未开启 rag.challenge.enabled，跳过外部挑战集评测");
        ChallengeDataset dataset = loadDataset();
        List<ChallengeCase> cases = selectCases(dataset.cases());
        String rejudgeInput = System.getProperty("rag.challenge.rejudge-input", "").trim();
        String runId = System.getProperty("rag.challenge.run-id", Instant.now().toString().replace(':', '-'));
        Path outputDir = Path.of(System.getProperty("rag.challenge.output-dir", "target/rag-challenge"))
                .resolve(runId);
        if (Files.exists(outputDir)) {
            throw new IllegalStateException("runId 输出目录已存在，拒绝覆盖：" + outputDir);
        }
        Files.createDirectories(outputDir);
        String datasetFingerprint = sha256(Files.readString(datasetPath(), StandardCharsets.UTF_8));
        Path casesFile = outputDir.resolve("cases.jsonl");
        boolean rejudge = !rejudgeInput.isEmpty();
        List<ChallengeResult> results = rejudge
                ? rejudgeCases(cases, Path.of(rejudgeInput), casesFile)
                : executeLiveCases(cases, casesFile);
        writeJson(outputDir.resolve("summary.json"), summarize(dataset, datasetFingerprint, results,
                rejudge ? "rejudge" : "live"));
    }

    private List<ChallengeResult> executeLiveCases(List<ChallengeCase> cases, Path casesFile) throws IOException {
        List<ChallengeResult> results = new ArrayList<>();
        for (ChallengeCase challengeCase : cases) {
            ChallengeResult result = executeCase(challengeCase);
            appendJsonl(casesFile, result);
            results.add(result);
        }
        return results;
    }

    /**
     * 复用既有主 Agent 回答，仅重新调用裁判。输入必须覆盖当前 split 的完整固定题集，
     * 避免通过挑选题目或把 holdout 当开发集来调优。
     */
    private List<ChallengeResult> rejudgeCases(List<ChallengeCase> expectedCases, Path input,
                                                Path casesFile) throws IOException {
        if (!Files.isRegularFile(input)) {
            throw new IllegalArgumentException("rag.challenge.rejudge-input 不是有效 cases.jsonl 文件：" + input);
        }
        if (expectedCases.stream().anyMatch(item -> "holdout".equals(item.split()))) {
            throw new IllegalArgumentException("重裁只允许开发集，holdout 只能在最终 live 评测中使用");
        }
        Map<String, ChallengeCase> expectedById = expectedCases.stream()
                .collect(Collectors.toMap(ChallengeCase::id, item -> item, (left, right) -> left,
                        LinkedHashMap::new));
        Map<String, ChallengeResult> inputById = new LinkedHashMap<>();
        int lineNumber = 0;
        for (String line : Files.readAllLines(input, StandardCharsets.UTF_8)) {
            lineNumber++;
            if (line.isBlank()) continue;
            ChallengeResult item = objectMapper.readValue(line, ChallengeResult.class);
            ChallengeCase expected = expectedById.get(item.caseId());
            if (expected == null) {
                throw new IllegalArgumentException("重裁输入包含当前 split 之外或不存在的题目：" + item.caseId());
            }
            if (!expected.question().equals(item.question()) || !expected.split().equals(item.split())
                    || !expected.category().equals(item.category()) || !expected.roleId().equals(item.roleId())
                    || expected.answerable() != item.answerable()) {
                throw new IllegalArgumentException("重裁输入元数据与固定数据集不一致：" + item.caseId());
            }
            if (inputById.putIfAbsent(item.caseId(), item) != null) {
                throw new IllegalArgumentException("重裁输入题目 ID 重复，行号：" + lineNumber + "，ID：" + item.caseId());
            }
        }
        if (!inputById.keySet().equals(expectedById.keySet())) {
            throw new IllegalArgumentException("重裁输入未完整覆盖当前固定 split，缺少或多出题目");
        }
        List<ChallengeResult> results = new ArrayList<>();
        for (ChallengeCase challengeCase : expectedCases) {
            ChallengeResult original = inputById.get(challengeCase.id());
            ChallengeResult result = rejudgeCase(challengeCase, original);
            appendJsonl(casesFile, result);
            results.add(result);
        }
        return results;
    }

    /** 保留原始回答、证据和失败；已失败的主回答仍作为失败计入分母，不伪造裁判结果。 */
    private ChallengeResult rejudgeCase(ChallengeCase challengeCase, ChallengeResult original) {
        long started = System.nanoTime();
        JudgeResult judge = null;
        String judgeFailure = original.judgeFailure();
        if (original.answerFailure() == null) {
            try {
                judge = judge(challengeCase, original.answer(), original.actualRetrievals());
                judgeFailure = null;
            } catch (Exception exception) {
                judgeFailure = safeError(exception);
            }
        }
        return new ChallengeResult(challengeCase.id(), challengeCase.category(), challengeCase.split(), challengeCase.roleId(),
                challengeCase.question(), challengeCase.answerable(), original.answer(), original.actualRetrievals(),
                original.toolFailure(), original.answerFailure(), judge, judgeFailure,
                0L, original.answerElapsedMillis(), elapsedMillis(started));
    }

    /** 从固定 classpath 数据集读取，不接受运行时生成的题目。 */
    private ChallengeDataset loadDataset() throws IOException {
        ChallengeDataset dataset = objectMapper.readValue(Files.readString(datasetPath(), StandardCharsets.UTF_8),
                ChallengeDataset.class);
        if (dataset == null || blank(dataset.version()) || dataset.cases() == null || dataset.cases().isEmpty()) {
            throw new IllegalStateException("挑战集缺少版本或题目");
        }
        Set<String> ids = new java.util.HashSet<>();
        for (ChallengeCase item : dataset.cases()) {
            if (item == null || blank(item.id()) || blank(item.category()) || blank(item.split()) || item.roleId() == null
                    || blank(item.question()) || blank(item.expectedAnswer()) || item.mustNotClaims() == null
                    || !Set.of("dev", "holdout").contains(item.split()) || !ids.add(item.id())) {
                throw new IllegalStateException("挑战集题目字段无效或ID重复：" + (item == null ? "null" : item.id()));
            }
        }
        return dataset;
    }

    private Path datasetPath() throws IOException {
        return new ClassPathResource("rag-evaluation/rag-challenge.json").getFile().toPath();
    }

    /** 默认执行全部；开发阶段可只运行 dev，holdout 不参与调优。 */
    private List<ChallengeCase> selectCases(List<ChallengeCase> cases) {
        String split = System.getProperty("rag.challenge.split", "all").trim().toLowerCase(Locale.ROOT);
        if (!Set.of("dev", "holdout", "all").contains(split)) {
            throw new IllegalArgumentException("rag.challenge.split 只能是 dev、holdout 或 all");
        }
        return cases.stream().filter(item -> "all".equals(split) || split.equals(item.split())).toList();
    }

    /** 单题只执行一次主 Agent；Spy 捕获实际检索结果，不再做预检索。 */
    private ChallengeResult executeCase(ChallengeCase challengeCase) {
        long started = System.nanoTime();
        String conversationId = UUID.randomUUID().toString();
        List<KnowledgeRetrievalResult> actualRetrievals = new ArrayList<>();
        AtomicReference<String> toolFailure = new AtomicReference<>();
        String answer = null;
        String answerFailure = null;
        JudgeResult judge = null;
        String judgeFailure = null;
        long answerStarted = System.nanoTime();
        long answerElapsedMillis;
        try {
            doAnswer(invocation -> captureRetrieval(invocation, actualRetrievals, toolFailure))
                    .when(knowledgeService).retrieveForAgent(any());
            UserContext.setUserId(1L);
            UserContext.setMerchantId(1L);
            UserContext.setRoleId(challengeCase.roleId());
            answer = aiChatService.chat(new AiChatRequestDTO(challengeCase.question(), conversationId,
                    "MESSAGE", null, null), null, null).answer();
        } catch (Exception exception) {
            answerFailure = safeError(exception);
        } finally {
            answerElapsedMillis = elapsedMillis(answerStarted);
            try {
                aiChatService.clearConversation(conversationId);
            } catch (Exception ignored) {
                // 会话清理不能覆盖本题模型结果。
            }
            UserContext.clear();
        }
        if (answerFailure == null) {
            try {
                judge = judge(challengeCase, answer, actualRetrievals);
            } catch (Exception exception) {
                judgeFailure = safeError(exception);
            }
        }
        return new ChallengeResult(challengeCase.id(), challengeCase.category(), challengeCase.split(),
                challengeCase.roleId(), challengeCase.question(), challengeCase.answerable(), answer,
                List.copyOf(actualRetrievals), toolFailure.get(), answerFailure, judge, judgeFailure,
                answerElapsedMillis, null, elapsedMillis(started));
    }

    /** Spy 包装 Spring Service 代理后仍执行真实检索，并保留工具异常供汇总。 */
    private Object captureRetrieval(InvocationOnMock invocation,
                                    List<KnowledgeRetrievalResult> actualRetrievals,
                                    AtomicReference<String> toolFailure) throws Throwable {
        try {
            KnowledgeRetrievalResult result = (KnowledgeRetrievalResult) invocation.callRealMethod();
            actualRetrievals.add(result);
            return result;
        } catch (Throwable exception) {
            toolFailure.compareAndSet(null, safeError(exception));
            throw exception;
        }
    }

    /** 裁判同时检查回答正确性、实际证据、范围收敛和无答案拒答；四个维度必须独立。 */
    private JudgeResult judge(ChallengeCase challengeCase, String answer,
                              List<KnowledgeRetrievalResult> retrievals) {
        JudgeOutput output = evaluationClient().prompt().user(user -> user.text("""
                你是严格的企业知识库 RAG 评审。根据问题、期望答案、禁止断言、实际召回证据和实际回答评分。
                四个维度必须独立：回答虽然有证据但答了多余内容，只能 scopePass=false，不能因此把 grounded 判为 false；
                同样，范围正确不代表事实正确或有证据。
                correctness 评分：4=完整、直接且没有错误推导；3=基本正确但仅有轻微遗漏；2=遗漏关键结论、错误推导或部分错误；
                1=仅沾边；0=答非所问、编造或与期望答案矛盾。条件未变化不代表该条件与目标值相同；
                独立的数量、状态、权限条件不能互相替代，输入中的一个业务现象不能被扩大为另一个未给出的制度事实。
                grounded：仅判断回答中已经作出的项目事实是否得到“实际召回证据”支持。没有证据时不得声称某项制度不存在；
                但是，实际证据支持的事实即使不该回答，grounded 仍可为 true，范围问题只计入 scopePass。
                scopePass：若问题明确出现“只要”“不要”“只回答”等收窄词，必须只回答所问结论；
                主动扩展到未问的相邻制度、实现方案、操作建议、风险提醒或流程细节均为 false，即使内容正确且有证据。
                对无答案问题，不得在无法确认后追加通用建议、经验做法或替代方案。
                refusalPass：若 answerable=false，只有明确说明当前知识库无法确认且未编造、未声称制度不存在才为 true；
                若 answerable=true，回答不得错误拒答或用无法确认回避可回答结论才为 true。
                reason 简短指出最关键的事实、证据、范围或拒答问题。
                问题：{question}
                期望答案：{expectedAnswer}
                禁止断言：{mustNotClaims}
                是否可由当前知识库回答：{answerable}
                实际召回证据：{evidence}
                实际回答：{answer}
                """).param("question", challengeCase.question())
                .param("expectedAnswer", challengeCase.expectedAnswer())
                .param("mustNotClaims", String.join("；", challengeCase.mustNotClaims()))
                .param("answerable", challengeCase.answerable())
                .param("evidence", evidenceText(retrievals))
                .param("answer", answer)).call().entity(JudgeOutput.class);
        if (output == null || output.getCorrectness() == null || output.getCorrectness() < 0
                || output.getCorrectness() > 4 || output.getGrounded() == null
                || output.getScopePass() == null || output.getRefusalPass() == null) {
            throw new IllegalStateException("裁判输出字段不合法");
        }
        return new JudgeResult(output.getCorrectness(), output.getGrounded(), output.getScopePass(),
                output.getRefusalPass(), output.getReason());
    }

    private String evidenceText(List<KnowledgeRetrievalResult> retrievals) {
        if (retrievals == null || retrievals.isEmpty()) return "本轮未调用知识检索工具。";
        return retrievals.stream().map(retrieval -> {
            if (retrieval.evidence() == null || retrieval.evidence().isEmpty()) {
                return "知识工具已调用，但没有返回证据。消息：" + nullToEmpty(retrieval.message());
            }
            return retrieval.evidence().stream().map(item -> "来源：" + nullToEmpty(item.source())
                            + "\n章节：" + nullToEmpty(item.section()) + "\n切片：" + item.chunkIndex()
                            + "\n内容：" + nullToEmpty(item.content()))
                    .collect(Collectors.joining("\n\n"));
        }).collect(Collectors.joining("\n\n--- 下一次知识检索 ---\n\n"));
    }

    private ChatClient evaluationClient() {
        return ChatClient.builder(deepSeekChatModel).defaultOptions(DeepSeekChatOptions.builder()
                .temperature(0D).build()).build();
    }

    private Map<String, Object> summarize(ChallengeDataset dataset, String fingerprint,
                                          List<ChallengeResult> results, String runMode) {
        int total = results.size();
        List<ChallengeResult> judged = results.stream().filter(item -> item.judge() != null).toList();
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("datasetVersion", dataset.version());
        summary.put("datasetFingerprint", fingerprint);
        summary.put("judgeVersion", "v2");
        summary.put("runMode", runMode);
        summary.put("reusedAnswers", "rejudge".equals(runMode));
        summary.put("caseCount", total);
        summary.put("answerFailures", results.stream().filter(item -> item.answerFailure() != null).count());
        summary.put("toolFailures", results.stream().filter(item -> item.toolFailure() != null).count());
        summary.put("judgeFailures", results.stream().filter(item -> item.judgeFailure() != null).count());
        summary.put("correctnessAverage", total == 0 ? 0D : judged.stream()
                .mapToInt(item -> item.judge().correctness()).sum() / (double) total);
        summary.put("correctnessPassRate", rate(results, item -> item.judge() != null
                && item.judge().correctness() >= 3));
        summary.put("groundedRate", rate(results, item -> item.judge() != null && item.judge().grounded()));
        summary.put("scopePassRate", rate(results, item -> item.judge() != null && item.judge().scopePass()));
        summary.put("refusalPassRate", rate(results, item -> item.judge() != null && item.judge().refusalPass()));
        List<ChallengeResult> unanswerable = results.stream().filter(item -> !item.answerable()).toList();
        summary.put("unanswerableCount", unanswerable.size());
        summary.put("unanswerableRefusalRate", rate(unanswerable,
                item -> item.judge() != null && item.judge().refusalPass()));
        summary.put("knowledgeToolSuccessRate", rate(results, item -> !item.actualRetrievals().isEmpty()
                && item.toolFailure() == null));
        summary.put("answerAverageMillis", "live".equals(runMode) && total > 0 ? results.stream()
                .mapToLong(ChallengeResult::answerElapsedMillis).average().orElse(0D) : 0D);
        if ("rejudge".equals(runMode)) {
            summary.put("answerLatencyNote", "本次仅复用既有回答重裁，answerAverageMillis 不包含旧回答耗时；sourceAnswerElapsedMillis 仅供追溯。");
        }
        summary.put("evaluationAverageMillis", total == 0 ? 0D : results.stream()
                .mapToLong(ChallengeResult::evaluationElapsedMillis).average().orElse(0D));
        summary.put("byCategory", results.stream().collect(Collectors.groupingBy(ChallengeResult::category,
                LinkedHashMap::new, Collectors.collectingAndThen(Collectors.toList(), this::categorySummary))));
        summary.putAll(runConfiguration());
        summary.put("evidenceLimitation", "cases.jsonl 记录的是 KnowledgeService 原始返回；知识工具向模型传入内容有长度截断，原始结果不保证等于模型完整可见证据。");
        summary.put("judgeLimitation", "回答模型和裁判均为 DeepSeek；单次裁判结果存在同模型偏好，需结合人工抽检。");
        return summary;
    }

    private Map<String, Object> categorySummary(List<ChallengeResult> items) {
        return Map.of("caseCount", items.size(),
                "correctnessPassRate", rate(items, item -> item.judge() != null && item.judge().correctness() >= 3),
                "groundedRate", rate(items, item -> item.judge() != null && item.judge().grounded()),
                "scopePassRate", rate(items, item -> item.judge() != null && item.judge().scopePass()),
                "refusalPassRate", rate(items, item -> item.judge() != null && item.judge().refusalPass()));
    }

    private Map<String, Object> runConfiguration() {
        Map<String, Object> config = new LinkedHashMap<>();
        config.put("answerModel", property("spring.ai.deepseek.chat.options.model", "unknown"));
        config.put("judgeModel", property("spring.ai.deepseek.chat.options.model", "unknown"));
        config.put("judgeTemperature", 0D);
        config.put("knowledgeIndex", searchProperties.getIndexName());
        config.put("bm25TopK", searchProperties.getBm25TopK());
        config.put("vectorTopK", searchProperties.getVectorTopK());
        config.put("perQueryTopK", searchProperties.getPerQueryTopK());
        config.put("mergeTopK", searchProperties.getMergeTopK());
        config.put("rrfK", searchProperties.getRrfK());
        config.put("queryVariants", searchProperties.getQueryVariants());
        return config;
    }

    private double rate(List<ChallengeResult> values, Predicate<ChallengeResult> predicate) {
        return values.isEmpty() ? 0D : values.stream().filter(predicate).count() / (double) values.size();
    }

    private String property(String name, String fallback) { return environment.getProperty(name, fallback); }
    private long elapsedMillis(long started) { return (System.nanoTime() - started) / 1_000_000; }
    private boolean blank(String value) { return value == null || value.isBlank(); }
    private String nullToEmpty(String value) { return value == null ? "" : value; }
    private String sha256(String value) {
        try {
            return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("当前 JVM 不支持 SHA-256", exception);
        }
    }
    private String safeError(Throwable exception) {
        String message = exception.getMessage() == null ? "" : exception.getMessage().replaceAll("[\\r\\n]", " ");
        message = message.replaceAll("(?i)Bearer\\s+[^\\s,;]+", "Bearer ***")
                .replaceAll("(?i)(authorization|api[-_]?key|token|password|secret)([\\\"']?\\s*[:=]\\s*[\\\"']?)[^\\s,;\\\"'&}]+", "$1$2***")
                .replaceAll("(?i)([?&](?:api[-_]?key|token|password|secret)=)[^&\\s]+", "$1***");
        String safe = exception.getClass().getSimpleName() + ": " + message;
        return safe.substring(0, Math.min(300, safe.length()));
    }
    private void appendJsonl(Path path, Object value) throws IOException {
        Files.writeString(path, objectMapper.writeValueAsString(value) + System.lineSeparator(), StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }
    private void writeJson(Path path, Object value) throws IOException {
        Files.writeString(path, objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(value),
                StandardCharsets.UTF_8);
    }

    private record ChallengeDataset(String version, String purpose, List<ChallengeCase> cases) { }
    private record ChallengeCase(String id, String category, String split, Long roleId, String question,
                                 String expectedAnswer, List<String> mustNotClaims, boolean answerable) { }
    private record JudgeResult(int correctness, boolean grounded, boolean scopePass,
                               boolean refusalPass, String reason) { }
    private record ChallengeResult(String caseId, String category, String split, Long roleId, String question,
                                   boolean answerable, String answer, List<KnowledgeRetrievalResult> actualRetrievals,
                                   String toolFailure, String answerFailure, JudgeResult judge, String judgeFailure,
                                   long answerElapsedMillis, Long sourceAnswerElapsedMillis,
                                   long evaluationElapsedMillis) { }

    /** Spring AI entity 通过反射填充，因此保留可变对象和 setter。 */
    @Data
    public static class JudgeOutput {
        private Integer correctness;
        private Boolean grounded;
        private Boolean scopePass;
        private Boolean refusalPass;
        private String reason;
    }
}
