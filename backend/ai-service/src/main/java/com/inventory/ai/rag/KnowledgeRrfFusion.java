package com.inventory.ai.rag;

import org.springframework.ai.document.Document;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 倒数排序融合（Reciprocal Rank Fusion）。
 *
 * <p>原理：对每路检索结果按排名赋分 score += 1 / (k + rank)，再按总分降序融合。
 * 只看排名不看原始分数，因此 BM25 分数与向量相似度分数量纲不同也可以直接融合；
 * 同一片段在单路内只计一次，跨路天然叠加。结果按融合分降序返回。</p>
 */
@Component
public class KnowledgeRrfFusion {

    /**
     * 融合多路已排序的候选片段。
     *
     * @param rankedLists 每路结果，列表顺序即排名（rank 从 1 开始）
     * @param k           RRF 平滑常数，通常取 60
     * @param topN        融合后保留的候选数；小于等于 0 时返回全部
     * @return 按融合分降序的片段列表
     */
    public List<Document> fuse(List<List<Document>> rankedLists, int k, int topN) {
        Map<String, Double> scores = new HashMap<>();
        Map<String, Document> documentsById = new LinkedHashMap<>();
        for (List<Document> rankedList : rankedLists) {
            // 单路内去重，避免同一片段被重复计分
            Set<String> seenInList = new HashSet<>();
            int rank = 1;
            for (Document document : rankedList) {
                String id = document.getId();
                if (id == null || id.isBlank() || !seenInList.add(id)) {
                    rank++;
                    continue;
                }
                documentsById.putIfAbsent(id, document);
                scores.merge(id, 1.0 / (k + rank), Double::sum);
                rank++;
            }
        }
        int limit = topN <= 0 ? scores.size() : topN;
        return documentsById.keySet().stream()
                .sorted(Comparator.comparingDouble((String id) -> scores.get(id)).reversed())
                .limit(limit)
                .map(documentsById::get)
                .collect(ArrayList::new, ArrayList::add, ArrayList::addAll);
    }
}
