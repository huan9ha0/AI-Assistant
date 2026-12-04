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


## 从哪里读代码

| 想看什么 | 从这里开始 |
| --- | --- |
| 一条请求怎么跑完并流式返回 | [AiChatController](backend/ai-service/src/main/java/com/inventory/ai/controller/AiChatController.java) → [AiConversationServiceImpl](backend/ai-service/src/main/java/com/inventory/ai/service/impl/AiConversationServiceImpl.java) → [AiChatServiceImpl](backend/ai-service/src/main/java/com/inventory/ai/service/impl/AiChatServiceImpl.java) → [AgentLoopExecutor](backend/ai-service/src/main/java/com/inventory/ai/agent/AgentLoopExecutor.java) |
| 预设查询和自定义 SQL 怎么限制权限 | [BusinessQueryTool](backend/ai-service/src/main/java/com/inventory/ai/query/BusinessQueryTool.java) / [AnalyticsQueryTool](backend/ai-service/src/main/java/com/inventory/ai/query/AnalyticsQueryTool.java) → [SqlGuard](backend/ai-service/src/main/java/com/inventory/ai/query/SqlGuard.java)（自定义 SQL） |
| 知识库怎么召回与重排 | [KnowledgeSearchTool](backend/ai-service/src/main/java/com/inventory/ai/tool/KnowledgeSearchTool.java) → [KnowledgeHybridRetriever](backend/ai-service/src/main/java/com/inventory/ai/rag/KnowledgeHybridRetriever.java) → [KnowledgeReranker](backend/ai-service/src/main/java/com/inventory/ai/rag/KnowledgeReranker.java) |
| 如何验证 Agent 没走偏 | [评测题集](backend/ai-service/src/test/resources/agent-evaluation/minimal-v1.json)和下面的评测命令 |

仓库提供独立的后端 API 和本地演示数据，不依赖进销存前端、业务服务或注册中心。完整架构见[设计说明](docs/design.md)。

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

需要 Docker Compose 2.24.1 或更新版本和可下载镜像的网络。Elasticsearch 构建时会自动下载并校验同版本的 IK 分词包，不用手动准备 ZIP。以下命令从仓库根目录执行。

```bash
test -f .env || cp infra/.env.example .env
# 填写 .env 中的数据库和 Redis 密码，以及内部调用密钥。
# 完整演示需要 DEEPSEEK_API_KEY 和 DASHSCOPE_API_KEY。
compose() { docker compose --env-file .env -f infra/compose.yaml "$@"; }

# 只启动并等待 MySQL；空数据卷首次启动时自动建表。
compose up -d --wait mysql

# 可选：在新建的演示库导入业务样本；已有数据跳过。
compose exec -T mysql \
  sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql --default-character-set=utf8mb4 -uroot' \
  < demo-data/seed.sql

# 只想启动中间件时用 compose up -d --build；下面显式启动后端及依赖。
compose up -d --build ai-service
# 启动完成后检查就绪状态。
curl -fsS http://127.0.0.1:8103/actuator/health/readiness
```

MySQL 使用 [schema.sql](demo-data/schema.sql) 建表；[seed.sql](demo-data/seed.sql) 只用作演示。

从旧版 Compose 升级时，沿用已有的根目录 `.env`。MySQL 和 Elasticsearch 的数据卷名称不变，不要运行 `down -v` 或对已有库重复导入样本。

### 请求示例

先在当前终端设置和 `.env` 相同的 `INTERNAL_CALL_SECRET`。这些身份头只用于本地模拟可信网关；不要把密钥写进浏览器或把本地演示端口暴露到公网。

```bash
# 本地首次体验制度问答时，管理员先把仓库内置文档写入知识索引。
curl -fsS -X POST http://127.0.0.1:8103/api/ai/knowledge/rebuild \
  -H "X-Internal-Token: $INTERNAL_CALL_SECRET" \
  -H 'X-Authenticated-User-Id: 1' -H 'X-Authenticated-Role-Id: 1'

curl -N -X POST http://127.0.0.1:8103/api/ai/chat \
  -H 'Content-Type: application/json' \
  -H "X-Internal-Token: $INTERNAL_CALL_SECRET" \
  -H 'X-Authenticated-User-Id: 1' -H 'X-Authenticated-Role-Id: 1' \
  -d '{"message":"盘点发现库存不一致时应该怎么处理？","conversationId":"demo-1","action":"MESSAGE"}'
```

角色 ID：1 管理员 / 2 采购 / 3 销售 / 4 商户。试业务数据查询前需导入样本。

## 调试

- `mvn verify` 运行常规测试；真实模型和数据库评测需要按上方方式单独开启。
- 可选：在 `.env` 配置自己的 `DASHSCOPE_RERANK_BASE_URL` 以启用重排。留空仍可用混合检索，保留融合后的结果顺序。
- 完整模型消息与工具结果默认不写入轨迹文件。仅用演示数据排查时，可在 `.env` 设置 `AI_AGENT_TRANSCRIPT=/app/logs/transcript.jsonl`，重建容器后在 `logs/agent/` 查看。
