package com.inventory.ai.evaluation;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch.core.SearchResponse;
import co.elastic.clients.elasticsearch.core.search.Hit;
import co.elastic.clients.elasticsearch.core.search.TotalHitsRelation;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.inventory.ai.AiServiceApplication;
import com.inventory.ai.dto.AiChatRequestDTO;
import com.inventory.ai.dto.KnowledgeSearchRequestDTO;
import com.inventory.ai.rag.KnowledgeRetrievalResult;
import com.inventory.ai.rag.KnowledgeSearchProperties;
import com.inventory.ai.service.AiChatService;
import com.inventory.ai.service.KnowledgeService;
import com.inventory.common.RoleConstants;
import com.inventory.common.UserContext;
import lombok.Data;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.deepseek.DeepSeekChatOptions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.fail;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * 离线 RAG 评测入口。
 *
 * <p>该类以 IT 命名，Surefire 的普通 {@code mvn test} 不会执行；还必须显式传入
 * {@code -Drag.eval.enabled=true} 和 {@code -Drag.eval.mode=generate|run}。生成模式只产出
 * DRAFT，运行模式只接受人工审核后的固定黄金集。</p>
 */
@SpringBootTest(classes = AiServiceApplication.class)
class RagEvaluationIT {

    private static final int CASE_COUNT = 50;
    private static final int SINGLE_COUNT = 35;
    private static final int MULTI_COUNT = 15;
    private static final List<Integer> KS = List.of(1, 3, 4);

    @Autowired @Qualifier("knowledgeElasticsearchClient") private ElasticsearchClient elasticsearchClient;
    @Autowired private KnowledgeSearchProperties searchProperties;
    @Autowired private KnowledgeService knowledgeService;
    @Autowired private AiChatService aiChatService;
    @Autowired @Qualifier("deepSeekChatModel") private ChatModel deepSeekChatModel;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private Environment environment;

    @AfterEach
    void clearIdentity() {
        UserContext.clear();
    }

    @Test
    void executeRagEvaluation() throws Exception {
        assumeTrue(Boolean.parseBoolean(System.getProperty("rag.eval.enabled", "false")),
                "未开启 rag.eval.enabled，跳过外部 RAG 评测");
        String mode = System.getProperty("rag.eval.mode", "").trim().toLowerCase(Locale.ROOT);
        if (!Set.of("generate", "run").contains(mode)) {
            fail("rag.eval.mode 必须是 generate 或 run");
        }

        List<CorpusChunk> corpus = loadCorpus();
        String fingerprint = corpusFingerprint(corpus);
        String runId = System.getProperty("rag.eval.run-id", Instant.now().toString().replace(':', '-'));
        Path goldsetPath = resolveGoldsetPath(mode, runId);
        Path outputDir = Path.of(System.getProperty("rag.eval.output-dir", "target/rag-evaluation"))
                .resolve(runId);
        Files.createDirectories(outputDir);
        if ("generate".equals(mode)) {
            generateDraft(corpus, fingerprint, goldsetPath, outputDir);
        } else {
            runApprovedGoldset(corpus, fingerprint, goldsetPath, outputDir);
        }
    }

    /** 从真实 ES 索引读取完整切片，评测索引名与生产检索配置保持一致。 */
    private List<CorpusChunk> loadCorpus() throws IOException {
        SearchResponse<Map> response = elasticsearchClient.search(search -> search
                .index(searchProperties.getIndexName())
                .size(10_000)
                .source(source -> source.filter(filter -> filter.excludes(List.of("embedding"))))
                .query(query -> query.matchAll(matchAll -> matchAll)), Map.class);
        List<CorpusChunk> chunks = new ArrayList<>();
        for (Hit<Map> hit : response.hits().hits()) {
            if (hit.source() != null) {
                toCorpusChunk(hit.source()).ifPresent(chunks::add);
            }
        }
        if (response.hits().total() != null
                && (response.hits().total().relation() == TotalHitsRelation.Gte
                || response.hits().total().value() > response.hits().hits().size())) {
            throw new IllegalStateException("知识索引切片超过本次读取上限，拒绝使用截断语料计算指纹");
        }
        if (chunks.isEmpty()) {
            throw new IllegalStateException("知识索引没有可评测的切片：" + searchProperties.getIndexName());
        }
        return chunks.stream().sorted(Comparator.comparing(CorpusChunk::source)
                .thenComparing(CorpusChunk::section).thenComparingInt(CorpusChunk::chunkIndex)).toList();
    }

    /** 兼容 Spring AI ES 文档的 content/metadata 存储格式，不猜测缺失元数据。 */
    private java.util.Optional<CorpusChunk> toCorpusChunk(Map source) {
        Object metadataObject = source.get("metadata");
        if (!(metadataObject instanceof Map metadata)) return java.util.Optional.empty();
        String document = stringValue(source.get("content"));
        String sourceName = stringValue(metadata.get("source"));
        String section = stringValue(metadata.get("section"));
        Integer chunkIndex = integerValue(metadata.get("chunkIndex"));
        if (document == null || document.isBlank() || sourceName == null || sourceName.isBlank()
                || section == null || section.isBlank() || chunkIndex == null || chunkIndex < 0) {
            return java.util.Optional.empty();
        }
        return java.util.Optional.of(new CorpusChunk(sourceName, section, chunkIndex, document));
    }

    /** 生成 DRAFT；不得把未经人工核验的数据直接用作运行集。 */
    private void generateDraft(List<CorpusChunk> corpus, String fingerprint,
                               Path goldsetPath, Path outputDir) throws IOException {
        if (Files.exists(goldsetPath)
                && !Boolean.parseBoolean(System.getProperty("rag.eval.overwrite-goldset", "false"))) {
            throw new IllegalStateException("草稿文件已存在；如确认覆盖请显式设置 rag.eval.overwrite-goldset=true");
        }
        Files.createDirectories(goldsetPath.toAbsolutePath().normalize().getParent());
        List<Selection> selections = stableSelections(corpus);
        ChatClient generator = evaluationClient(0.2D);
        List<GoldCase> cases = new ArrayList<>();
        for (int index = 0; index < selections.size(); index++) {
            Selection selection = selections.get(index);
            String typeRequirement = "MULTI".equals(selection.type())
                    ? "问题和参考答案必须联合使用全部给定片段；不能只依赖其中一个片段。"
                    : "问题和参考答案只能依赖这一条给定片段。";
            GeneratedQuestion generated = generator.prompt().user(user -> user.text("""
                    根据给出的进销存知识片段，生成一个自然的中文用户问题和一段可由片段完全支持的参考答案。
                    问题不要直接复制章节标题、不要复制原文长句、不要提及“片段”或“文档”。
                    类型要求：{typeRequirement}
                    只能输出结构化字段 question、referenceAnswer。
                    知识片段：{evidence}
                    """).param("typeRequirement", typeRequirement).param("evidence", selection.evidenceText())).call().entity(GeneratedQuestion.class);
            if (generated == null || blank(generated.getQuestion()) || blank(generated.getReferenceAnswer())) {
                throw new IllegalStateException("模型未生成有效测试问题，序号=" + (index + 1));
            }
            cases.add(new GoldCase(String.format("RAG-%03d", index + 1), selection.type(),
                    generated.getQuestion().trim(), generated.getReferenceAnswer().trim(),
                    selection.keys(), "DRAFT"));
        }
        Goldset goldset = new Goldset(fingerprint, cases);
        writeJson(goldsetPath, goldset);
        Path casesFile = outputDir.resolve("cases.jsonl");
        Files.writeString(casesFile, "", StandardCharsets.UTF_8);
        writeJsonl(casesFile, cases);
        writeJson(outputDir.resolve("run-metadata.json"), new RunMetadata(fingerprint,
                goldsetFingerprint(goldset), configurationFingerprint(),
                cases.stream().map(GoldCase::caseId).toList()));
        writeJson(outputDir.resolve("summary.json"), Map.of("mode", "generate", "caseCount", cases.size(),
                "corpusFingerprint", fingerprint, "goldsetPath", goldsetPath.toString()));
        Files.writeString(outputDir.resolve("summary.md"), "# RAG 评测草稿\n\n已生成 50 条 DRAFT。"
                + "请人工审核后把 reviewStatus 改为 APPROVED，再执行 run。\n", StandardCharsets.UTF_8);
    }

    /** 校验批准集后执行真实检索、主 Agent 回答和裁判评分。 */
    private void runApprovedGoldset(List<CorpusChunk> corpus, String fingerprint,
                                    Path goldsetPath, Path outputDir) throws IOException {
        Goldset goldset = objectMapper.readValue(Files.readString(goldsetPath), Goldset.class);
        validateGoldset(goldset, corpus, fingerprint);
        List<String> selectedCaseIds = selectCaseIds(
                goldset.cases().stream().map(GoldCase::caseId).toList(),
                System.getProperty("rag.eval.case-ids"));
        Map<String, GoldCase> goldCasesById = goldset.cases().stream().collect(Collectors.toMap(
                GoldCase::caseId, item -> item));
        List<GoldCase> selectedCases = selectedCaseIds.stream().map(goldCasesById::get).toList();
        Path casesFile = outputDir.resolve("cases.jsonl");
        String goldsetFingerprint = goldsetFingerprint(goldset);
        Set<String> completed = validateExistingRun(
                outputDir, casesFile, selectedCases, fingerprint, goldsetFingerprint);
        Map<RagChunkKey, CorpusChunk> corpusByKey = corpus.stream().collect(Collectors.toMap(
                CorpusChunk::key, chunk -> chunk));
        List<CaseResult> results = new ArrayList<>();
        for (GoldCase goldCase : selectedCases) {
            if (completed.contains(goldCase.caseId())) continue;
            CaseResult result = executeCase(goldCase, corpusByKey);
            appendJsonl(casesFile, result);
            results.add(result);
        }
        List<CaseResult> allResults = readCaseResults(casesFile);
        Map<String, Object> summary = summarize(
                goldset, allResults, completed.size(), fingerprint, goldsetFingerprint);
        writeJson(outputDir.resolve("summary.json"), summary);
        Files.writeString(outputDir.resolve("summary.md"), summaryMarkdown(summary), StandardCharsets.UTF_8);
    }

    /**
     * 解析本次运行的 caseId；未配置时执行完整黄金集，配置后必须是非空、无重复的已知 ID。
     */
    List<String> selectCaseIds(List<String> allCaseIds, String configuredCaseIds) {
        if (configuredCaseIds == null) return List.copyOf(allCaseIds);
        if (configuredCaseIds.isBlank()) {
            throw new IllegalArgumentException("rag.eval.case-ids 不能为空白；未配置时才执行完整黄金集");
        }
        List<String> selected = new ArrayList<>();
        for (String rawCaseId : configuredCaseIds.split(",", -1)) {
            String caseId = rawCaseId.trim();
            if (caseId.isEmpty()) {
                throw new IllegalArgumentException("rag.eval.case-ids 不允许包含空 caseId");
            }
            selected.add(caseId);
        }
        if (new LinkedHashSet<>(selected).size() != selected.size()) {
            throw new IllegalArgumentException("rag.eval.case-ids 不允许包含重复 caseId");
        }
        Set<String> knownCaseIds = new HashSet<>(allCaseIds);
        List<String> unknownCaseIds = selected.stream()
                .filter(caseId -> !knownCaseIds.contains(caseId)).toList();
        if (!unknownCaseIds.isEmpty()) {
            throw new IllegalArgumentException("rag.eval.case-ids 包含不存在的 caseId："
                    + String.join(",", unknownCaseIds));
        }
        return List.copyOf(selected);
    }

    /** 保持 35 单片段、15 多片段；先覆盖每个来源，其余按稳定哈希选择。 */
    List<Selection> stableSelections(List<CorpusChunk> corpus) {
        List<CorpusChunk> sorted = corpus.stream().sorted(Comparator.comparing(this::stableOrder)).toList();
        Map<String, List<CorpusChunk>> bySource = corpus.stream().collect(Collectors.groupingBy(
                CorpusChunk::source, LinkedHashMap::new, Collectors.toList()));
        if (bySource.size() < 5) throw new IllegalStateException("当前知识库不足 5 份文档，不能生成覆盖性评测集");
        List<Selection> result = new ArrayList<>();
        Set<String> usedSelections = new HashSet<>();
        bySource.values().stream().map(list -> list.stream().min(Comparator.comparing(this::stableOrder)).orElseThrow())
                .forEach(chunk -> addSelection(result, usedSelections, "SINGLE", List.of(chunk)));
        for (CorpusChunk chunk : sorted) {
            if (result.size() >= SINGLE_COUNT) break;
            addSelection(result, usedSelections, "SINGLE", List.of(chunk));
        }
        Map<String, List<CorpusChunk>> bySection = corpus.stream().collect(Collectors.groupingBy(
                chunk -> chunk.source() + "\u0000" + chunk.section()));
        List<List<CorpusChunk>> multiCandidates = bySection.values().stream()
                .filter(list -> list.size() >= 2)
                .map(list -> list.stream().sorted(Comparator.comparing(this::stableOrder)).toList())
                .sorted(Comparator.comparing(list -> stableOrder(list.get(0)))).toList();
        // 每轮从各章节各取一对，优先保证文档/章节覆盖；单题与多片段题允许复用 chunk。
        for (int round = 0; result.size() < CASE_COUNT; round++) {
            boolean added = false;
            for (List<CorpusChunk> group : multiCandidates) {
                int start = round * 2;
                if (start + 1 >= group.size()) continue;
                added |= addSelection(result, usedSelections, "MULTI",
                        List.of(group.get(start), group.get(start + 1)));
                if (result.size() >= CASE_COUNT) break;
            }
            if (!added) break;
        }
        long multiCount = result.stream().filter(selection -> "MULTI".equals(selection.type())).count();
        if (result.size() != CASE_COUNT || multiCount != MULTI_COUNT) {
            throw new IllegalStateException("当前 chunk 分布不足以稳定生成 35 SINGLE + 15 MULTI 测试项");
        }
        return result;
    }

    private boolean addSelection(List<Selection> result, Set<String> usedSelections,
                                 String type, List<CorpusChunk> chunks) {
        if ("SINGLE".equals(type) && result.stream().filter(item -> "SINGLE".equals(item.type())).count() >= SINGLE_COUNT) return false;
        if ("MULTI".equals(type) && result.stream().filter(item -> "MULTI".equals(item.type())).count() >= MULTI_COUNT) return false;
        String signature = type + ":" + chunks.stream().map(chunk -> chunk.key().toString())
                .collect(Collectors.joining("|"));
        if (!usedSelections.add(signature)) return false;
        result.add(new Selection(type, chunks));
        return true;
    }

    /** 单条失败写入 JSONL，不会从汇总分母中静默排除。 */
    private CaseResult executeCase(GoldCase goldCase, Map<RagChunkKey, CorpusChunk> corpusByKey) {
        long started = System.nanoTime();
        List<RagChunkKey> retrieved = List.of();
        Map<String, RagMetricCalculator.Metrics> metrics = Map.of();
        String retrievalFailure = null;
        String answer = null;
        boolean knowledgeToolAttempted = false;
        String answerFailure = null;
        long answerElapsedMillis;
        JudgeResult judge = null;
        String judgeFailure = null;
        String conversationId = UUID.randomUUID().toString();
        try {
            KnowledgeSearchRequestDTO request = new KnowledgeSearchRequestDTO();
            request.setQuestion(goldCase.question());
            request.setTopK(4);
            KnowledgeRetrievalResult retrieval = knowledgeService.retrieveForAgent(request);
            retrieved = retrieval.evidence().stream()
                    .filter(evidence -> evidence.source() != null && evidence.chunkIndex() != null)
                    .map(evidence -> new RagChunkKey(evidence.source(), evidence.chunkIndex())).toList();
            metrics = new LinkedHashMap<>();
            for (Integer k : KS) metrics.put("@" + k, RagMetricCalculator.calculate(goldCase.goldChunks(), retrieved, k));
        } catch (Exception exception) {
            retrievalFailure = safeError(exception);
        }
        long answerStarted = System.nanoTime();
        try {
            UserContext.setUserId(1L);
            UserContext.setMerchantId(1L);
            UserContext.setRoleId(RoleConstants.SYSTEM_ADMIN);
            boolean[] toolCalled = {false};
            answer = aiChatService.chat(new AiChatRequestDTO(goldCase.question(), conversationId,
                    "MESSAGE", null, null), (agent, tool) -> {
                if ("search_knowledge".equals(tool)) toolCalled[0] = true;
            }, null).answer();
            knowledgeToolAttempted = toolCalled[0];
        } catch (Exception exception) {
            answerFailure = safeError(exception);
        } finally {
            answerElapsedMillis = elapsedMillis(answerStarted);
            // 主 Agent 会写 Redis 会话记忆；评测必须隔离并尽力清理，清理异常不覆盖原结果。
            try { aiChatService.clearConversation(conversationId); } catch (Exception ignored) { }
            UserContext.clear();
        }
        if (answerFailure == null) {
            try { judge = judgeWithRetry(goldCase, answer, corpusByKey); }
            catch (Exception exception) { judgeFailure = safeError(exception); }
        }
        return new CaseResult(goldCase.caseId(), goldCase.type(), retrieved, metrics, answer,
                knowledgeToolAttempted, judge, retrievalFailure, answerFailure, judgeFailure,
                answerElapsedMillis, elapsedMillis(started));
    }

    /** 裁判格式失败只重试一次，二次失败按单条失败处理。 */
    private JudgeResult judgeWithRetry(GoldCase goldCase, String answer, Map<RagChunkKey, CorpusChunk> corpusByKey) {
        RuntimeException last = null;
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                JudgeOutput output = evaluationClient(0D).prompt().user(user -> user.text("""
                        你是严格的 RAG 回答评审。根据问题、参考答案、黄金证据和实际回答评分。
                        relevanceScore 评分：4=完整且直接解决问题；3=基本正确仅轻微遗漏；2=部分相关但漏关键结论；
                        1=仅沾边无法解决；0=答非所问、拒答或明显矛盾。grounded 表示回答是否有黄金证据支持；reason 简短说明。
                        问题：{question}
                        参考答案：{reference}
                        黄金证据：{evidence}
                        实际回答：{answer}
                        """).param("question", goldCase.question()).param("reference", goldCase.referenceAnswer())
                        .param("evidence", goldCase.goldChunks().stream().map(corpusByKey::get)
                                .map(CorpusChunk::evidenceText).collect(Collectors.joining("\n\n")))
                        .param("answer", answer)).call().entity(JudgeOutput.class);
                if (output == null || output.getRelevanceScore() == null || output.getRelevanceScore() < 0
                        || output.getRelevanceScore() > 4 || output.getGrounded() == null) {
                    throw new IllegalStateException("裁判输出字段不合法");
                }
                return new JudgeResult(output.getRelevanceScore(), output.getGrounded(), output.getReason());
            } catch (RuntimeException exception) {
                last = exception;
            }
        }
        throw new IllegalStateException("裁判输出解析失败", last);
    }

    private ChatClient evaluationClient(double temperature) {
        return ChatClient.builder(deepSeekChatModel).defaultOptions(DeepSeekChatOptions.builder()
                .temperature(temperature).build()).build();
    }

    private void validateGoldset(Goldset goldset, List<CorpusChunk> corpus, String fingerprint) {
        if (goldset == null || !fingerprint.equals(goldset.corpusFingerprint())) fail("知识库指纹不一致，请重新生成并审核黄金集");
        if (goldset.cases() == null || goldset.cases().size() != CASE_COUNT) fail("运行集必须恰好包含 50 条数据");
        if (goldset.cases().stream().anyMatch(item -> !"APPROVED".equals(item.reviewStatus()))) fail("运行集必须全部 APPROVED");
        if (goldset.cases().stream().filter(item -> "SINGLE".equals(item.type())).count() != SINGLE_COUNT
                || goldset.cases().stream().filter(item -> "MULTI".equals(item.type())).count() != MULTI_COUNT) fail("运行集必须为 35 SINGLE + 15 MULTI");
        Set<RagChunkKey> corpusKeys = corpus.stream().map(CorpusChunk::key).collect(Collectors.toSet());
        Set<String> caseIds = new HashSet<>();
        Set<String> questions = new HashSet<>();
        for (GoldCase item : goldset.cases()) {
            boolean typeGoldInvalid = ("SINGLE".equals(item.type()) && item.goldChunks() != null && item.goldChunks().size() != 1)
                    || ("MULTI".equals(item.type()) && item.goldChunks() != null && item.goldChunks().size() < 2)
                    || (item.goldChunks() != null && new HashSet<>(item.goldChunks()).size() != item.goldChunks().size());
            if (blank(item.caseId()) || blank(item.question()) || blank(item.referenceAnswer())
                    || item.goldChunks() == null || item.goldChunks().isEmpty() || !caseIds.add(item.caseId())
                    || !questions.add(item.question().trim()) || typeGoldInvalid
                    || item.goldChunks().stream().anyMatch(key -> !corpusKeys.contains(key))) {
                fail("黄金集存在重复、空字段或失效 chunk：" + item.caseId());
            }
        }
        if (goldset.cases().stream().flatMap(item -> item.goldChunks().stream()).map(RagChunkKey::source).distinct().count() < 5) {
            fail("黄金集未覆盖当前 5 份知识文档");
        }
    }

    private Map<String, Object> summarize(Goldset goldset, List<CaseResult> current, int skipped,
                                          String fingerprint, String goldsetFingerprint) {
        int retrievalFailures = (int) current.stream().filter(result -> result.retrievalFailure() != null).count();
        int answerFailures = (int) current.stream().filter(result -> result.answerFailure() != null).count();
        int judgeFailures = (int) current.stream().filter(result -> result.judgeFailure() != null).count();
        List<CaseResult> retrievalSucceeded = current.stream().filter(result -> result.retrievalFailure() == null).toList();
        List<CaseResult> answerSucceeded = current.stream().filter(result -> result.answerFailure() == null).toList();
        List<CaseResult> judgeSucceeded = current.stream().filter(result -> result.judgeFailure() == null && result.judge() != null).toList();
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("mode", "run"); summary.put("corpusFingerprint", fingerprint);
        summary.put("goldsetFingerprint", goldsetFingerprint); summary.put("goldsetCases", goldset.cases().size());
        summary.put("executedCases", current.size()); summary.put("skippedExistingCases", skipped);
        summary.put("retrievalFailures", retrievalFailures); summary.put("answerFailures", answerFailures); summary.put("judgeFailures", judgeFailures);
        summary.put("retrievalDenominator", retrievalSucceeded.size()); summary.put("answerDenominator", answerSucceeded.size());
        summary.put("judgeDenominator", judgeSucceeded.size());
        for (Integer k : KS) {
            String suffix = "@" + k;
            summary.put("hit" + suffix, average(retrievalSucceeded, result -> result.metrics().get(suffix).hit()));
            summary.put("recall" + suffix, average(retrievalSucceeded, result -> result.metrics().get(suffix).recall()));
        }
        summary.put("agentAverageRelevanceScore", average(judgeSucceeded,
                result -> result.judge().relevanceScore()));
        summary.put("agentRelevancePassRate", rate(judgeSucceeded,
                result -> result.judge().relevanceScore() >= 3));
        summary.put("agentGroundedRate", rate(judgeSucceeded, result -> result.judge().grounded()));
        summary.put("knowledgeToolAttemptRate", rate(answerSucceeded, CaseResult::knowledgeToolAttempted));
        List<CaseResult> toolAttempted = judgeSucceeded.stream()
                .filter(CaseResult::knowledgeToolAttempted).toList();
        summary.put("knowledgeToolAttemptedJudgeDenominator", toolAttempted.size());
        summary.put("knowledgeToolAttemptedAverageRelevanceScore", average(
                toolAttempted, result -> result.judge().relevanceScore()));
        summary.put("answerMetricScope", "完整主Agent回答质量；工具回调只能证明尝试调用，不能证明工具成功");
        summary.put("answerLatencyP95Millis", percentile95(answerSucceeded, CaseResult::answerElapsedMillis));
        summary.put("answerLatencyP95Denominator", answerSucceeded.size());
        summary.put("endToEndLatencyP95Millis", percentile95(answerSucceeded, CaseResult::evaluationElapsedMillis));
        summary.put("endToEndLatencyP95Denominator", answerSucceeded.size());
        summary.put("byType", Map.of("SINGLE", typeMetrics(retrievalSucceeded, "SINGLE"), "MULTI", typeMetrics(retrievalSucceeded, "MULTI")));
        summary.put("bySource", sourceMetrics(goldset, retrievalSucceeded));
        summary.putAll(runConfiguration());
        return summary;
    }

    private double average(List<CaseResult> values, java.util.function.ToDoubleFunction<CaseResult> mapper) {
        return values.isEmpty() ? 0D : values.stream().mapToDouble(mapper).average().orElse(0D);
    }

    private double rate(List<CaseResult> values, java.util.function.Predicate<CaseResult> predicate) {
        return values.isEmpty() ? 0D : (double) values.stream().filter(predicate).count() / values.size();
    }

    private long percentile95(List<CaseResult> values,
                              java.util.function.ToLongFunction<CaseResult> mapper) {
        if (values.isEmpty()) return 0L;
        List<Long> sorted = values.stream().mapToLong(mapper).boxed().sorted().toList();
        return sorted.get((int) Math.ceil(sorted.size() * 0.95D) - 1);
    }

    private Map<String, Object> typeMetrics(List<CaseResult> all, String type) {
        List<CaseResult> values = all.stream().filter(item -> type.equals(item.type())).toList();
        return Map.of("denominator", values.size(), "hit@4", average(values, item -> item.metrics().get("@4").hit()),
                "recall@4", average(values, item -> item.metrics().get("@4").recall()));
    }

    /** 按黄金集主来源拆分检索指标；当前多片段样本均来自同一文档章节。 */
    private Map<String, Object> sourceMetrics(Goldset goldset, List<CaseResult> all) {
        Map<String, String> sourceByCase = goldset.cases().stream().collect(Collectors.toMap(
                GoldCase::caseId, item -> item.goldChunks().get(0).source()));
        Map<String, Object> result = new LinkedHashMap<>();
        all.stream().collect(Collectors.groupingBy(item -> sourceByCase.get(item.caseId())))
                .forEach((source, values) -> result.put(source, Map.of(
                        "denominator", values.size(),
                        "hit@4", average(values, item -> item.metrics().get("@4").hit()),
                        "recall@4", average(values, item -> item.metrics().get("@4").recall()))));
        return result;
    }

    private String corpusFingerprint(List<CorpusChunk> corpus) {
        String normalized = corpus.stream().sorted(Comparator.comparing(CorpusChunk::source)
                        .thenComparing(CorpusChunk::section).thenComparingInt(CorpusChunk::chunkIndex)
                        .thenComparing(chunk -> sha256(chunk.content())))
                .map(chunk -> chunk.source() + "\t" + chunk.section() + "\t"
                        + chunk.chunkIndex() + "\t" + sha256(chunk.content()))
                .collect(Collectors.joining("\n"));
        return sha256(normalized);
    }

    private String goldsetFingerprint(Goldset goldset) {
        try {
            return sha256(objectMapper.writeValueAsString(goldset));
        } catch (IOException exception) {
            throw new IllegalStateException("黄金集无法计算指纹", exception);
        }
    }

    private String configurationFingerprint() {
        try {
            return sha256(objectMapper.writeValueAsString(runConfiguration()));
        } catch (IOException exception) {
            throw new IllegalStateException("评测配置无法计算指纹", exception);
        }
    }

    private String stableOrder(CorpusChunk chunk) { return sha256(chunk.source() + "\t" + chunk.section() + "\t" + chunk.chunkIndex()); }
    private Path resolveGoldsetPath(String mode, String runId) {
        String configured = System.getProperty("rag.eval.goldset");
        if (configured != null && !configured.isBlank()) return Path.of(configured);
        String root = System.getProperty("maven.multiModuleProjectDirectory", System.getProperty("user.dir"));
        String fileName = "generate".equals(mode)
                ? "rag-goldset.draft." + runId + ".json" : "rag-goldset.json";
        return Path.of(root, "backend/services/ai-service/src/test/resources/rag-evaluation", fileName);
    }
    private String sha256(String value) {
        try { return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (NoSuchAlgorithmException exception) { throw new IllegalStateException("当前 JVM 不支持 SHA-256", exception); }
    }
    private String stringValue(Object value) { return value == null ? null : value.toString(); }
    private Integer integerValue(Object value) { try { return value instanceof Number n ? n.intValue() : value == null ? null : Integer.valueOf(value.toString()); } catch (NumberFormatException e) { return null; } }
    private boolean blank(String value) { return value == null || value.isBlank(); }
    private long elapsedMillis(long started) { return (System.nanoTime() - started) / 1_000_000; }
    private String safeError(Exception exception) {
        String message = exception.getMessage() == null ? "" : exception.getMessage().replaceAll("[\\r\\n]", " ");
        message = message.replaceAll("(?i)Bearer\\s+[^\\s,;]+", "Bearer ***")
                .replaceAll("(?i)(authorization|api[-_]?key|token|password|secret)([\\\"']?\\s*[:=]\\s*[\\\"']?)[^\\s,;\\\"'&}]+", "$1$2***")
                .replaceAll("(?i)([?&](?:api[-_]?key|token|password|secret)=)[^&\\s]+", "$1***");
        String safe = exception.getClass().getSimpleName() + ": " + message;
        return safe.substring(0, Math.min(300, safe.length()));
    }

    private Set<String> validateExistingRun(Path outputDir, Path casesFile, List<GoldCase> selectedCases,
                                            String fingerprint, String goldsetFingerprint) throws IOException {
        Path metadataFile = outputDir.resolve("run-metadata.json");
        List<String> expectedIds = selectedCases.stream().map(GoldCase::caseId).toList();
        String configFingerprint = configurationFingerprint();
        if (Files.exists(metadataFile)) {
            RunMetadata metadata = objectMapper.readValue(Files.readString(metadataFile), RunMetadata.class);
            if (!fingerprint.equals(metadata.corpusFingerprint())
                    || !goldsetFingerprint.equals(metadata.goldsetFingerprint())
                    || !configFingerprint.equals(metadata.configurationFingerprint())
                    || !new LinkedHashSet<>(expectedIds).equals(new LinkedHashSet<>(metadata.caseIds()))) {
                throw new IllegalStateException("runId 已关联其他语料、黄金集或评测配置，拒绝混入结果");
            }
        } else {
            writeJson(metadataFile, new RunMetadata(
                    fingerprint, goldsetFingerprint, configFingerprint, expectedIds));
        }
        Set<String> allowed = new HashSet<>(expectedIds);
        Set<String> ids = existingCaseIds(casesFile);
        if (ids.size() != readCaseResults(casesFile).size() || !allowed.containsAll(ids)) {
            throw new IllegalStateException("已有 cases.jsonl 含重复或不属于当前黄金集的 caseId");
        }
        return ids;
    }

    private Map<String, Object> runConfiguration() {
        Map<String, Object> config = new LinkedHashMap<>();
        config.put("answerModel", property("spring.ai.deepseek.chat.options.model", "unknown"));
        config.put("answerTemperature", property("spring.ai.deepseek.chat.options.temperature", "unknown"));
        config.put("judgeModel", property("spring.ai.deepseek.chat.options.model", "unknown"));
        config.put("judgeTemperature", 0D);
        config.put("embeddingModel", property("spring.ai.openai.embedding.options.model", "unknown"));
        config.put("rerankModel", property("knowledge.rerank.model", "unknown"));
        config.put("topK", 4); config.put("knowledgeIndex", searchProperties.getIndexName());
        config.put("bm25TopK", searchProperties.getBm25TopK()); config.put("vectorTopK", searchProperties.getVectorTopK());
        config.put("perQueryTopK", searchProperties.getPerQueryTopK()); config.put("mergeTopK", searchProperties.getMergeTopK());
        config.put("rrfK", searchProperties.getRrfK()); config.put("queryVariants", searchProperties.getQueryVariants());
        config.put("gitCommit", gitCommit());
        return config;
    }

    private String property(String name, String fallback) { return environment.getProperty(name, fallback); }
    private String gitCommit() {
        try {
            Process process = new ProcessBuilder("git", "rev-parse", "HEAD").redirectErrorStream(true).start();
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
            return process.waitFor() == 0 && output.matches("[0-9a-fA-F]{40}") ? output : "unknown";
        } catch (Exception ignored) { return "unknown"; }
    }

    private Set<String> existingCaseIds(Path casesFile) throws IOException {
        if (!Files.exists(casesFile)) return Set.of();
        Set<String> ids = new HashSet<>();
        for (String line : Files.readAllLines(casesFile, StandardCharsets.UTF_8)) {
            if (!line.isBlank()) ids.add(objectMapper.readTree(line).path("caseId").asText());
        }
        return ids;
    }
    private List<CaseResult> readCaseResults(Path casesFile) throws IOException {
        if (!Files.exists(casesFile)) return List.of();
        List<CaseResult> results = new ArrayList<>();
        for (String line : Files.readAllLines(casesFile, StandardCharsets.UTF_8)) {
            if (!line.isBlank()) results.add(objectMapper.readValue(line, CaseResult.class));
        }
        return results;
    }
    private void appendJsonl(Path file, Object value) throws IOException { Files.writeString(file, objectMapper.writeValueAsString(value) + System.lineSeparator(), StandardCharsets.UTF_8, java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND); }
    private void writeJsonl(Path file, List<?> values) throws IOException { for (Object value : values) appendJsonl(file, value); }
    private void writeJson(Path path, Object value) throws IOException { Files.writeString(path, objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(value), StandardCharsets.UTF_8); }
    private String summaryMarkdown(Map<String, Object> summary) { return "# RAG 评测结果\n\n" + summary.entrySet().stream().map(entry -> "- " + entry.getKey() + ": " + entry.getValue()).collect(Collectors.joining("\n")) + "\n"; }

    record CorpusChunk(String source, String section, int chunkIndex, String content) {
        RagChunkKey key() { return new RagChunkKey(source, chunkIndex); }
        String evidenceText() { return "来源：" + source + "\n章节：" + section + "\n切片：" + chunkIndex + "\n内容：" + content; }
    }
    record Selection(String type, List<CorpusChunk> chunks) { List<RagChunkKey> keys() { return chunks.stream().map(CorpusChunk::key).toList(); } String evidenceText() { return chunks.stream().map(chunk -> "来源：" + chunk.source() + "\n章节：" + chunk.section() + "\n内容：" + chunk.content()).collect(Collectors.joining("\n\n")); } }
    private record Goldset(String corpusFingerprint, List<GoldCase> cases) { }
    private record RunMetadata(String corpusFingerprint, String goldsetFingerprint,
                               String configurationFingerprint, List<String> caseIds) { }
    private record GoldCase(String caseId, String type, String question, String referenceAnswer, List<RagChunkKey> goldChunks, String reviewStatus) { }
    private record JudgeResult(int relevanceScore, boolean grounded, String reason) { }
    private record CaseResult(String caseId, String type, List<RagChunkKey> retrievedChunks,
                              Map<String, RagMetricCalculator.Metrics> metrics, String answer,
                              boolean knowledgeToolAttempted, JudgeResult judge, String retrievalFailure,
                              String answerFailure, String judgeFailure, long answerElapsedMillis,
                              long evaluationElapsedMillis) { }

    /** Spring AI 的 entity 反射填充目标，需要无参构造和 setter。 */
    @Data
    public static class GeneratedQuestion { private String question; private String referenceAnswer; }
    /** Spring AI 的 entity 反射填充目标，需要无参构造和 setter。 */
    @Data
    public static class JudgeOutput { private Integer relevanceScore; private Boolean grounded; private String reason; }
}
