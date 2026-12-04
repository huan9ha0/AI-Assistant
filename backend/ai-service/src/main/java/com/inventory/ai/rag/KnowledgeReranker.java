package com.inventory.ai.rag;

import com.inventory.ai.diagnostics.AiDiagnosticTrace;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 知识片段重排组件：调用 qwen3-rerank（DashScope 百炼 MaaS 网关）对召回候选重排，
 * 再截取最终证据数量；重排不可用时保留原（BM25+向量 RRF 融合后）顺序。
 */
@Slf4j
@Component
public class KnowledgeReranker {

    // 候选片段过长会抬高请求 token 并逼近服务端单条上限，超限会直接 HTTP 400 而非截断，
    // 故每条裁剪到该字符数以内再提交；10 × 600 字符对 qwen3-rerank 上下文安全。
    private static final int MAX_CANDIDATE_LENGTH = 600;
    /** 参与重排的候选数量上限（来自跨路 RRF 融合的 mergeTopK）。 */
    private static final int MAX_RERANK_CANDIDATES = 10;
    /** 候选数接近最终数量时跳过重排，直接截断，减少一次外部调用。 */
    private static final int SKIP_RERANK_MARGIN = 2;

    private final DashScopeRerankClient rerankClient;

    public KnowledgeReranker(DashScopeRerankClient rerankClient) {
        this.rerankClient = rerankClient;
    }

    /**
     * 根据用户问题重新排列候选片段，并截取最终证据数量。
     */
    public List<Document> rerank(
            String question,
            List<Document> candidates,
            int finalTopK
    ) {
        if (candidates.isEmpty()) {
            recordSkipped(question, finalTopK, "没有候选片段");
            return List.of();
        }
        if (!rerankClient.isConfigured()) {
            recordSkipped(question, finalTopK, "未配置重排服务");
            return fallback(candidates, finalTopK);
        }
        // 候选已不多时重排收益低，直接截断以节省一次外部调用
        if (candidates.size() <= finalTopK + SKIP_RERANK_MARGIN) {
            recordSkipped(question, finalTopK, "候选数量接近最终数量，跳过重排");
            return candidates.stream().limit(finalTopK).toList();
        }
        // 候选数超出上限时先按原顺序截断，缩小输入规模
        final List<Document> rerankCandidates = candidates.size() > MAX_RERANK_CANDIDATES
                ? candidates.subList(0, MAX_RERANK_CANDIDATES) : candidates;

        log.info("知识片段重排开始，question={}, 候选数={}", question, rerankCandidates.size());
        try {
            List<String> documents = rerankCandidates.stream()
                    .map(this::truncateText)
                    .toList();
            recordRequest(question, finalTopK, documents);
            List<Integer> ranked = rerankClient.rerank(question, documents, finalTopK);
            if (ranked.isEmpty()) {
                log.warn("知识片段重排返回空结果，保留原检索顺序");
                recordFallback(question, "重排返回空索引");
                return fallback(rerankCandidates, finalTopK);
            }
            List<Document> evidence = ranked.stream()
                    .filter(index -> index >= 0 && index < rerankCandidates.size())
                    .map(rerankCandidates::get)
                    .toList();
            // 数量不足说明有非法索引，退化为稳定的原顺序截断
            if (evidence.size() < finalTopK) {
                log.warn("知识片段重排结果索引非法，保留原检索顺序");
                recordFallback(question, "重排返回非法或数量不足的索引：" + ranked);
                return fallback(rerankCandidates, finalTopK);
            }
            log.info("知识片段重排成功，question={}, 选入候选索引={}", question, ranked);
            Map<String, Object> fields = new LinkedHashMap<>();
            fields.put("question", question);
            fields.put("rankedIndexes", ranked);
            fields.put("finalTopK", finalTopK);
            AiDiagnosticTrace.event("knowledge.rerank.result", fields);
            return evidence;
        } catch (Exception exception) {
            log.warn("知识片段重排失败，保留原检索顺序，异常类型：{}",
                    exception.getClass().getSimpleName());
            recordFallback(question, "重排调用失败：" + exception.getClass().getSimpleName());
            return fallback(rerankCandidates, finalTopK);
        }
    }

    /** 裁剪超长片段，避免请求超限触发服务端 HTTP 400。 */
    private String truncateText(Document candidate) {
        String text = candidate.getText();
        if (text == null) {
            return "";
        }
        return text.length() <= MAX_CANDIDATE_LENGTH
                ? text : text.substring(0, MAX_CANDIDATE_LENGTH);
    }

    /** 重排不可用时保留原（BM25+向量 RRF 融合后）顺序。 */
    private List<Document> fallback(List<Document> candidates, int finalTopK) {
        return candidates.stream().limit(finalTopK).toList();
    }

    /** 保存实际提交重排服务的裁剪文本和原始候选索引，便于核对重排输入。 */
    private void recordRequest(String question, int finalTopK, List<String> documents) {
        if (AiDiagnosticTrace.current() == null) {
            return;
        }
        List<Map<String, Object>> candidates = new ArrayList<>();
        for (int index = 0; index < documents.size(); index++) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("index", index);
            item.put("content", documents.get(index));
            candidates.add(item);
        }
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("question", question);
        fields.put("finalTopK", finalTopK);
        fields.put("candidates", candidates);
        AiDiagnosticTrace.event("knowledge.rerank.request", fields);
    }

    /** 记录跳过或降级原因，避免把原顺序误看成重排成功。 */
    private void recordSkipped(String question, int finalTopK, String reason) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("question", question);
        fields.put("finalTopK", finalTopK);
        fields.put("reason", reason);
        AiDiagnosticTrace.event("knowledge.rerank.skipped", fields);
    }

    private void recordFallback(String question, String reason) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("question", question);
        fields.put("reason", reason);
        AiDiagnosticTrace.event("knowledge.rerank.fallback", fields);
    }
}
