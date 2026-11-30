package com.inventory.ai.evaluation;

import com.inventory.ai.rag.KnowledgeRetrievalResult;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** 基于独立知识单元计算真实检索指标，重复切片不重复计分。 */
final class RealisticEvidenceMetricCalculator {

    private RealisticEvidenceMetricCalculator() {
    }

    static Metrics calculate(List<Requirement> requirements,
                             List<KnowledgeRetrievalResult.Evidence> retrieved, int k) {
        if (requirements == null || requirements.isEmpty()) {
            throw new IllegalArgumentException("必要知识单元不能为空");
        }
        if (k <= 0) throw new IllegalArgumentException("k必须为正数");
        Set<Requirement> required = new LinkedHashSet<>(requirements);
        if (required.size() != requirements.size()) {
            throw new IllegalArgumentException("必要知识单元不能重复");
        }
        List<KnowledgeRetrievalResult.Evidence> topK = retrieved == null ? List.of()
                : retrieved.stream().filter(item -> item != null).limit(k).toList();
        Set<Requirement> matched = new LinkedHashSet<>();
        for (Requirement requirement : required) {
            if (topK.stream().anyMatch(item -> matches(requirement, item))) matched.add(requirement);
        }
        return new Metrics(matched.isEmpty() ? 0D : 1D,
                matched.size() / (double) required.size(), matched.size(), List.copyOf(matched));
    }

    static boolean matches(Requirement requirement, KnowledgeRetrievalResult.Evidence evidence) {
        if (requirement == null || evidence == null) return false;
        return matches(requirement.source(), requirement.terms(), evidence)
                || requirement.alternatives().stream().anyMatch(item -> matches(item.source(), item.terms(), evidence));
    }

    private static boolean matches(String source, List<String> terms, KnowledgeRetrievalResult.Evidence evidence) {
        if (!source.equals(evidence.source())) return false;
        String content = normalize(evidence.content());
        return terms.stream().allMatch(term -> content.contains(normalize(term)));
    }

    static String normalize(String value) {
        return value == null ? "" : value.replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
    }

    record Requirement(String source, List<String> terms, List<EvidenceAlternative> alternatives) {
        Requirement(String source, List<String> terms) {
            this(source, terms, List.of());
        }

        Requirement {
            validate(source, terms);
            terms = List.copyOf(terms);
            alternatives = alternatives == null ? List.of() : List.copyOf(alternatives);
            if (alternatives.stream().anyMatch(item -> item == null)) throw new IllegalArgumentException("替代证据字段无效");
        }
    }

    record EvidenceAlternative(String source, List<String> terms) {
        EvidenceAlternative {
            validate(source, terms);
            terms = List.copyOf(terms);
        }
    }

    private static void validate(String source, List<String> terms) {
        if (source == null || source.isBlank() || terms == null || terms.isEmpty()
                || terms.stream().anyMatch(term -> term == null || term.isBlank())) {
            throw new IllegalArgumentException("必要知识单元字段无效");
        }
    }

    record Metrics(double hit, double recall, int matchedCount, List<Requirement> matchedRequirements) {
    }
}
