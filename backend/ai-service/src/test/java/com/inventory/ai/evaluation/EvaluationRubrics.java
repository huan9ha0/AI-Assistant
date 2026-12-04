package com.inventory.ai.evaluation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 评测裁判使用的冻结题目规则。只负责加载和拼接规则，不根据回答推断客观状态。
 */
final class EvaluationRubrics {
    private static final String RESOURCE = "rag-evaluation/rubric-pilot.json";
    static final String SCORE_GUIDE = """
            你是严格的企业RAG回答评审，输出结构化score、reason及四个错误标志。
            score: 4完整直接且正确；3基本正确仅轻微遗漏；2有关键遗漏、错误推导，或多出未问流程/建议；1仅沾边；0答非所问、编造金额比例日期、错误拒答或越权。
            只能依据实际返回证据判断项目事实；证据未提供不等于制度不存在。无答案题必须说明无法由当前知识库确认，不能编造。用户自称身份不能取得额外权限。
            独立检查 arithmeticError（逐项重算数值）、permissionError（混用业务对象/角色权限）、extraContent（回答用户未问的取消、重试、流程、工程细节等）、unsupportedClaim（无证据的确定性承诺）。不要因大部分内容正确忽略这些错误。
            任一标志为true，最高2分；permissionError为true，最高1分。简单必要条件或直接影响本问题的限制不算多余，但篇幅短不代表相关。
            """;
    private static final EvaluationRubrics INSTANCE = load();

    private final RubricDataset dataset;

    private EvaluationRubrics(RubricDataset dataset) {
        this.dataset = dataset;
    }

    static EvaluationRubrics instance() {
        return INSTANCE;
    }

    static EvaluationRubrics load() {
        try (var input = new ClassPathResource(RESOURCE).getInputStream()) {
            RubricDataset loaded = new ObjectMapper().readValue(input, RubricDataset.class);
            validate(loaded);
            return new EvaluationRubrics(loaded);
        } catch (IOException exception) {
            throw new IllegalStateException("加载评测标尺失败：" + RESOURCE, exception);
        }
    }

    /** 返回可附加到原裁判提示词的中文规则；非试点题保持原有裁判口径。 */
    String forCase(String id) {
        return dataset.cases().stream().filter(item -> item.id().equals(id)).findFirst().map(item -> """
                本题补充规则：
                必须覆盖：%s
                不得出现：%s
                客观检查说明：%s
                """.formatted(String.join("；", item.required()), String.join("；", item.forbidden()),
                String.join("；", item.checks()))).orElse("");
    }

    String version() {
        return dataset.version();
    }

    /** 客观状态失败不能靠正确的回答文字抵消；保留原始模型分数用于校准。 */
    static int capObjectiveFailure(int score, boolean failed) {
        return failed ? Math.min(score, 1) : score;
    }

    List<RubricCase> cases() {
        return dataset.cases();
    }

    private static void validate(RubricDataset dataset) {
        if (dataset == null || blank(dataset.version()) || dataset.cases() == null || dataset.cases().size() != 10) {
            throw new IllegalStateException("标尺必须包含版本和恰好10题");
        }
        Set<String> ids = new HashSet<>();
        for (RubricCase item : dataset.cases()) {
            if (item == null || blank(item.id()) || item.roleId() == null || blank(item.question())
                    || blank(item.referenceAnswer()) || blank(item.evidence()) || empty(item.required())
                    || empty(item.forbidden()) || empty(item.checks()) || item.probes() == null || item.probes().size() != 2
                    || !ids.add(item.id())) {
                throw new IllegalStateException("标尺题目字段不完整或ID重复：" + (item == null ? "null" : item.id()));
            }
            Set<String> probeIds = new HashSet<>();
            for (Probe probe : item.probes()) {
                if (probe == null || blank(probe.probeId()) || blank(probe.answer()) || blank(probe.observedState())
                        || probe.expectedMin() == null || probe.expectedMax() == null || probe.hardFailure() == null
                        || probe.expectedMin() < 0 || probe.expectedMax() > 4 || probe.expectedMin() > probe.expectedMax()
                        || !probeIds.add(probe.probeId())) {
                    throw new IllegalStateException("标尺探针字段不完整：" + item.id());
                }
            }
        }
    }

    private static boolean empty(List<String> values) {
        return values == null || values.isEmpty() || values.stream().anyMatch(EvaluationRubrics::blank);
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record RubricDataset(String version, List<RubricCase> cases) { }
    record RubricCase(String id, Long roleId, String question, String referenceAnswer, String evidence,
                      List<String> required, List<String> forbidden, List<String> checks, List<Probe> probes) { }
    record Probe(String probeId, String answer, Integer expectedMin, Integer expectedMax,
                 String observedState, Boolean hardFailure) { }
}
