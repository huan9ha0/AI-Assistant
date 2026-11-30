# RAG 分块质量评估框架

> 记录于分块策略重构完成后。后续任何分块/检索调参都按此框架度量，避免"凭感觉优化"。

## 核心原则

1. **分块质量 ≠ 答案质量**。分块错误会先在检索层暴露，等到答案变差时已难定位。
2. 诊断顺序固定为 **L1 结构 → L3 检索 → L4 端到端**，不要跳步。
3. 指标必须可重复计算，且分块参数变化后仍可比（不绑定 chunkIndex）。

## L1 结构指标（零成本，秒级）

针对结构感知分块，参考 StrucChunk (2026) 的评估口径。

| 指标 | 定义 | 计算方式 |
|------|------|---------|
| Section Coverage | 有真实章节路径的块占比 | `count(section ∉ {"", "文档说明"}) / total` |
| Boundary Precision | 边界落在章节边界上的比例 | `count(块起点为标题) / total` |
| Table Integrity | 表格块保留表头的比例 | `count(含 \|[\s\-:\|]+\| 分隔行) / 表格块数` |
| Size Compliance | 长度落在合理区间的比例 | `min_chunk ≤ len ≤ token_limit×2.5` |
| Structure-driven Ratio | 由结构切分产生的块占比 | `count(splitLevel=SECTION) / total` |
| Heading Depth | 章节层级深度 | `mean(section.count(" > ") + 1)` |

参考基线（2026-11 重构后）：Section Coverage 100%、Structure-driven 89%、Table Integrity 100%、Size Compliance 85%。

对照：StrucChunk 论文中传统 Recursive 分块 Section Coverage 0% / Boundary Precision 7.7%，结构感知版为 100% / 100%。

## L2 语义指标（低成本，需 embedding）

参考 Adaptive Chunking (LREC 2026) 的内在指标。

| 指标 | 定义 | 目标区间 |
|------|------|---------|
| Intrachunk Cohesion (ICC) | chunk 内相邻句向量相似度均值 | 0.5 ~ 0.75 |
| Redundancy | 相邻 chunk 的 n-gram 重叠率 | 越低越好，过高说明切分冗余 |
| Self-Containment | 脱离文档能否独立理解 | LLM 判定或指代词启发式 |

```python
ICC = mean(cosine(emb(s_i), emb(s_i+1)) for i in range(len(sentences) - 1))
```

## L3 检索指标（核心外在指标）

| 指标 | 定义 |
|------|------|
| Recall@k | 相关块被召回的比例 |
| MRR | 首个相关块排名的倒数均值 |
| nDCG@k | 考虑排序位置的增益 |
| Hit Rate@k | 至少命中一个相关块的问题占比 |
| Context Precision (RAGAS) | 召回块中真正有用的比例，按位置加权 |
| Context Recall (RAGAS) | 参考答案信息点被覆盖的比例 |
| **Token-level IoU** | 按 token 而非 chunk 计算召回，避免大块占便宜 |

Token-level IoU 对本项目尤为关键：结构分块后 chunk 变大，按 chunk 计分会产生"虚假提升"。

```python
IoU = |retrieved_tokens ∩ gold_tokens| / |retrieved_tokens ∪ gold_tokens|
```

## L4 端到端（成本最高，最后做）

- Faithfulness：答案的每条断言是否都能被召回上下文支撑
- Answer Relevancy
- Factual Correctness

50 条 goldset × 每条 3~4 次 LLM 调用，成本高，仅在 L1/L3 无异常时才做。

## 诊断树

```
Recall@5 低
  ├─ Section Coverage 低      → 解析/分块问题（标题未识别）
  ├─ Boundary Precision 低    → 切分点错误（表格被切、句子被截断）
  ├─ Size Compliance 低       → token 上限配置不当
  └─ L1 均正常
       ├─ ICC 过低            → chunk 混多话题，embedding 被稀释
       └─ 检索层问题           → embedding 模型 / BM25 权重 / RRF k 值 / rerank
```

## Goldset 标注要求

**不要**用 `source + chunkIndex`（分块一变即失效）。改用原文片段：

```json
{
  "caseId": "RAG-001",
  "question": "...",
  "goldSnippets": [
    { "source": "API接口文档.md", "text": "只有在审核通过时，系统才会调整库存" }
  ]
}
```

评测时用文本匹配判断命中（`chunk.contains(snippet.normalize())`），好处：
- 改分块参数无需重标
- 天然支持 Token-level IoU
- 评测资产可长期复用

## 简历表述

> 建立分块质量三层评估体系（结构 / 语义 / 检索），修复前 Section Coverage 0% → 100%，语义切分调用占比 100% → 0%，Recall@5 提升 X%。
