# 企业进销存 AI 助手

面向进销存场景的业务助手：**能查、能分析、能查制度，不能写**。

一个受控的 Agent 循环，而不是"把数据库丢给大模型"。

```
用户提问
   ↓
Agent 循环（每轮一次模型决策，Java 校验并执行工具）
   ├── 13 个预设查询     YAML 模板，参数强类型，启动时校验
   ├── 受控自定义 SQL    仅管理员，SqlGuard 限表/禁字段/限扫描行数
   ├── 知识库检索        混合检索 + 重排，只放业务规则
   └── 按需挂载的方法论   到达条件才加载，不占常驻上下文
   ↓
答案（受角色与行级权限约束）
```

## 三条硬边界

**AI 不写**。没有任何建单、改单、调拨、确认执行的工具。用户要求写操作时，说明能力边界并指向功能页面。

**数据范围在 SQL 层强制**。商户按 `merchant_id`、销售按 `responsible_id`，由拼接 SQL 时注入，模型参数和提示词都改不了。无权查询不进入 `tools` 数组。

**表结构不交给模型**。13 个高频问题走人写好的 YAML，只有预设查询表达不了时才允许自定义 SQL，且必须过白名单、禁字段、限扫描行数。

## 代码怎么读

| 想了解 | 看这里 |
|---|---|
| 决策循环、预算、并行工具 | `agent/AgentLoopExecutor.java` |
| 原生工具调用协议校验 | `agent/AgentDecisionService.java` |
| 工作记忆与证据管理 | `agent/AgentWorkingMemory.java` |
| 预设查询与角色过滤 | `query/QueryTemplateRegistry.java` |
| 行级权限注入 | `query/TemplateBinder.java` |
| 自定义 SQL 守卫 | `query/SqlGuard.java` |
| 分块策略 | `rag/ingestion/HierarchicalKnowledgeChunker.java` |
| token 预算压缩 | `memory/SummarizingChatMemory.java` |
| 评测框架 | `src/test/java/.../evaluation/MinimalAgentEvaluationIT.java` |

13 个预设查询在 `resources/queries/*.yml`，提示词在 `resources/prompts/*.st`，
两者都不内联在 Java 里。

## 评测

27 道题：16 黄金集 + 10 挑战集 + 1 多步分析。三层判分：

1. **程序断言** —— 答案正则、禁词、工具名/参数/顺序/次数/可见范围
2. **LLM 裁判** —— 任务完成度与路径合理性各 0–2 分，两者看不同材料
3. **人工校准** —— 盲评导出、SHA-256 对齐、人机分差对比

分析题直连 MySQL，用 `Plan.stages` 校验下钻路径而不只看最终数字。

```bash
scripts/run-minimal-agent-evaluation.sh check          # 模拟模型自检
scripts/run-minimal-agent-evaluation.sh db-test        # 权限过滤，真实 MySQL
scripts/run-minimal-agent-evaluation.sh analysis-check # 分析题参考答案核验
scripts/run-minimal-agent-evaluation.sh data-check     # 数据库快照与题集一致
scripts/run-minimal-agent-evaluation.sh run --judge    # 真实模型
```

## 跑起来

需要 Docker。演示数据（4 商户 / 16 SKU / 4 仓库 / 12 采购单 / 24 销售单）
由 `docker/mysql/init/` 在首次启动时导入，与 AI 部分无关，只是让查询有数据可查。

```bash
cp .env.example .env    # 填 DB_PASSWORD / REDIS_PASSWORD / INTERNAL_CALL_SECRET /
                        #    DEEPSEEK_API_KEY / DASHSCOPE_API_KEY
docker compose -f docker-compose.ai.yml up -d

curl -X POST http://localhost:8103/api/ai/chat \
  -H 'Content-Type: application/json' \
  -H "X-Internal-Token: $INTERNAL_CALL_SECRET" \
  -H 'X-Authenticated-User-Id: 1' -H 'X-Authenticated-Role-Id: 1' \
  -d '{"message":"最近一个月销售情况怎么样","conversationId":"demo-1","action":"MESSAGE"}'
```

角色 ID：1 管理员 / 2 采购 / 3 销售 / 4 商户。

## 调试

设置 `AI_AGENT_TRANSCRIPT=/app/logs/transcript.jsonl` 后，每次模型请求（完整消息与工具清单）、
模型响应、工具返回值都会逐条写入 JSONL，可直接回放一次完整任务。

默认关闭；写文件失败不影响业务。

## 进一步阅读

- [关键设计决策](docs/design.md) —— 为什么这样做
- [RAG 分块设计与评测](docs/rag-chunking-evaluation.md)
- [评测集构造方法](docs/rag-testset-construction.md)
