# 本地演示与评测

网页体验和角色切换见 [README 快速开始](../README.md#快速开始)。例如，分别用管理员、销售、商户问「查询最近 30 天的销售订单」，对比全部订单、自己负责的订单和自己商户的订单。

如果只想试 API，先启动后端，确认[后端已就绪](http://127.0.0.1:8103/actuator/health/readiness)。下面是 API 示例，不需要前端。终端中的 `INTERNAL_CALL_SECRET` 应与 `.env` 一致；身份头仅用于本地模拟可信网关，不要把密钥放进浏览器或把端口暴露到公网。

## 试库存查询

只在新建的本地演示库导入[样本数据](../demo-data/seed.sql)；已按 README 导入就跳过。

```bash
docker compose --env-file .env -f infra/compose.yaml exec -T mysql \
  sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql --default-character-set=utf8mb4 -uroot' \
  < demo-data/seed.sql
```

用管理员身份发起对话：

```bash
curl -N -X POST http://127.0.0.1:8103/api/ai/chat \
  -H 'Content-Type: application/json' \
  -H "X-Internal-Token: $INTERNAL_CALL_SECRET" \
  -H 'X-Authenticated-User-Id: 1' -H 'X-Authenticated-Role-Id: 1' \
  -d '{"message":"查询 SKU 1 在仓库 1 的可用库存。","conversationId":"demo-stock","action":"MESSAGE"}'
```

角色 ID：1 管理员 / 2 采购 / 3 销售 / 4 商户。

## 试制度问答

首次使用时，用管理员身份把内置文档写入知识索引（不需要导入库存样本）：

```bash
curl -fsS -X POST http://127.0.0.1:8103/api/ai/knowledge/rebuild \
  -H "X-Internal-Token: $INTERNAL_CALL_SECRET" \
  -H 'X-Authenticated-User-Id: 1' -H 'X-Authenticated-Role-Id: 1'
```

然后复用上面的对话请求，把 `message` 改为「盘点发现库存不一致时应该怎么处理？」，`conversationId` 换成 `demo-policy`。

**从旧版 Compose 升级：**沿用根目录的 `.env`，保留现有数据卷，不要运行 `down -v` 或重复导入样本。

## 评测

- `check`：模拟模型自检，不调用真实模型。
- `db-test`：使用临时 MySQL 验证角色过滤和管理员分析，不需要模型 Key；DBHub 传输层由测试替代。
- `run --judge`：真实模型回答 26 道常规与挑战题，工具返回使用固定样本；可用 LLM 裁判辅助检查。
- `analysis-run --case-ids A01`：单独运行多步分析题，使用真实模型和本地 MySQL。先按上面步骤导入样本。
- `analysis-check` 和 `data-check`：分别核验参考 SQL、业务和身份快照；需要已导入样本的本地 MySQL，不调用模型。

从仓库根目录运行。调用真实模型前，要在当前终端导出 `DEEPSEEK_API_KEY`；只填写 Compose 的 `.env` 不够。

```bash
scripts/run-minimal-agent-evaluation.sh db-test
scripts/run-minimal-agent-evaluation.sh run --judge
scripts/run-minimal-agent-evaluation.sh analysis-run --case-ids A01
```

## 代码入口

- 对话与工具调用：[AiChatController](../backend/ai-service/src/main/java/com/inventory/ai/controller/AiChatController.java)、[AgentLoopExecutor](../backend/ai-service/src/main/java/com/inventory/ai/agent/AgentLoopExecutor.java)
- 预设查询与自定义 SQL：[BusinessQueryTool](../backend/ai-service/src/main/java/com/inventory/ai/query/BusinessQueryTool.java)、[SqlGuard](../backend/ai-service/src/main/java/com/inventory/ai/query/SqlGuard.java)
- 制度检索：[KnowledgeHybridRetriever](../backend/ai-service/src/main/java/com/inventory/ai/rag/KnowledgeHybridRetriever.java)
