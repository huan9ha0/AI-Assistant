# RAG 离线评测

评测分两步，默认 `mvn test` 不会调用 ES、Embedding、Rerank 或 DeepSeek。

1. 生成草稿：`mvn -pl backend/services/ai-service -am "-Dtest=RagEvaluationIT" "-Dsurefire.failIfNoSpecifiedTests=false" "-Drag.eval.enabled=true" "-Drag.eval.mode=generate" test`
2. 人工审核同目录下生成的 `rag-goldset.draft.<runId>.json`：确认问题自然、参考答案由指定 chunk 支持，把每条 `reviewStatus` 改为 `APPROVED`，审核完成后另存为 `rag-goldset.json`。
3. 执行评测：将上面的 `generate` 改为 `run`。

生成模式默认不会覆盖已有文件；显式指定同名 `rag.eval.goldset` 时，也必须额外传入 `-Drag.eval.overwrite-goldset=true` 才允许覆盖。运行模式要求恰好 50 条、35 条 SINGLE、15 条 MULTI，且知识库指纹与当前 ES 完全一致；不满足即停止。

结果输出到 `target/rag-evaluation/<runId>/`：`cases.jsonl` 是逐条明细，`summary.json` 和 `summary.md` 是汇总。传入同一个 `-Drag.eval.run-id=<runId>` 可跳过已落盘的 `caseId` 并继续执行；语料、黄金集、模型或检索配置变化时会拒绝混跑。

Hit/Recall 直接评估知识检索链路。回答相关性评估的是完整主 Agent 最终回答；`knowledgeToolAttemptRate` 只能说明 Agent 尝试调用了知识工具，不能证明工具执行成功，因此报告不会把它冒充为严格的 RAG 回答质量。

这些结果只能说明当前本地依赖与模型配置下的结果，不代表线上质量或生产 SLA。

需要可用的 Elasticsearch 索引 `inventory-knowledge`、Embedding、Rerank 与 DeepSeek 配置。可用系统属性 `rag.eval.goldset`、`rag.eval.output-dir` 覆盖输入、输出路径。
