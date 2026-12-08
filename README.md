# 企业进销存 AI 助手

用自然语言查库存、分析业务数据、查询制度。助手按登录角色限制可见数据，不执行建单、改单或调拨。仓库提供独立的 Spring Boot 后端，可以用本地样本体验，不依赖完整的进销存系统。

## 架构

```mermaid
graph LR
    Client["业务系统或调用方"] --> Agent["Spring Boot<br/>Agent"]
    Agent --> Model["DeepSeek<br/>模型决策"]
    Agent --> Query["业务查询工具"]
    Query --> DBHub["DBHub<br/>只读访问"]
    DBHub --> MySQL["MySQL<br/>进销存数据"]
    Agent --> RAG["制度检索"]
    RAG --> ES["Elasticsearch<br/>制度知识库"]
```

## 核心设计

- **Agent 决策，Java 执行。** 模型决定是否调用工具，Java 只提供当前角色可用的工具，并校验调用参数。
- **业务查询只读，权限由服务端执行。** 常见问题用预设 SQL；只有管理员可以用受限的自定义 SQL。销售按负责人、商户按商户范围过滤，模型不能用提示词改变查询范围。DBHub 使用 MySQL 只读账号。
- **制度问答先查依据。** 在制度文档里同时做关键词检索和向量检索，再用检索结果回答。重排可选，不影响基本检索。

## 怎么验证

[权限测试](backend/ai-service/src/test/java/com/inventory/ai/evaluation/AgentDatabaseEvaluationTest.java)在隔离 MySQL 里放入两笔订单：销售只能查自己负责的订单，商户只能查自己的订单，管理员能查两笔。另有 [27 道评测题](backend/ai-service/src/test/resources/agent-evaluation/minimal-v1.json)，检查答案、工具调用和分析步骤。[评测指南](docs/demo-and-evaluation.md#评测)区分了哪些测试使用真实 MySQL，哪些使用固定的工具返回。

## 快速开始

在仓库根目录执行。需要 Docker Compose 2.24.1 或以上。

**1. 配置。** 创建 `.env`，按[模板](infra/.env.example)填写数据库和 Redis 密码、内部调用密钥，以及演示需要的 DeepSeek 和 DashScope API Key。

```bash
test -f .env || cp infra/.env.example .env
```

**2. 启动。** 一条命令启动后端和依赖：

```bash
docker compose --env-file .env -f infra/compose.yaml up -d --build ai-service
```

**3. 体验。** 后端就绪后，在新建的本地演示库导入一次样本，再启动演示页（需要 Node.js 22+）：

```bash
docker compose --env-file .env -f infra/compose.yaml exec -T mysql \
  sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql --default-character-set=utf8mb4 -uroot' \
  < demo-data/seed.sql
cd frontend
npm ci
npm run demo
```

打开 [本地演示页](http://127.0.0.1:5173/demo)，在顶部「演示角色」选择管理员、采购管理员、销售或商户。不用输密码，切回原角色能继续该角色在当前标签页的对话。

只对本机和样本库使用演示模式；`npm run dev` 保留原进销存登录，仍需要完整进销存后端。[制度问答和评测](docs/demo-and-evaluation.md)
