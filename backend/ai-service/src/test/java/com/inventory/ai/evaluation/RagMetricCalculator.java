package com.inventory.ai.evaluation;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** RAG 检索指标的纯计算逻辑，不依赖 Spring、ES 或模型服务。 */
final class RagMetricCalculator {

    private RagMetricCalculator() {
    }

    /** 对每个 K 计算是否命中与召回率；相同 chunk 只计一次。 */
    static Metrics calculate(Collection<RagChunkKey> gold, List<RagChunkKey> retrieved, int k) {
        if (k <= 0) {
            throw new IllegalArgumentException("k必须为正数");
        }
        if (gold == null || gold.isEmpty()) {
            throw new IllegalArgumentException("goldChunks不能为空");
        }
        Set<RagChunkKey> goldSet = Set.copyOf(gold);
        if (goldSet.size() != gold.size()) {
            throw new IllegalArgumentException("goldChunks不能重复");
        }
        Set<RagChunkKey> topK = new LinkedHashSet<>();
        for (RagChunkKey key : retrieved) {
            if (key != null) topK.add(key);
            if (topK.size() >= k) break;
        }
        long matched = topK.stream().filter(goldSet::contains).count();
        return new Metrics(matched > 0 ? 1D : 0D, (double) matched / goldSet.size(), (int) matched);
    }

    record Metrics(double hit, double recall, int matchedCount) {
    }
}
