# 演示数据

- [`schema.sql`](schema.sql)：当前业务表、查询索引和固定角色。只在 MySQL 的空数据卷首次启动时自动执行。数据库与账号由 Compose 的初始化脚本创建。
- [`seed.sql`](seed.sql)：可选的演示账号和样本数据，不会自动导入；按照[快速开始](../README.md#快速开始)在新建的本地演示库里导入一次。已有数据卷不会重新初始化；不要把这两个 SQL 当作旧库升级脚本。
- [`identity-local.sql.example`](identity-local.sql.example)：可选本地账号模板，不会自动执行；只在需要时按文件注释操作。

AI 助手通过 MCP 使用 `ai_investigator_ro` 查询；[权限脚本](mysql-init/07-grant-ai-investigator-readonly.sh)在建表后运行，仍然只授予指定表的 `SELECT`，不包括 `sys_user`、幂等表或 MQ 表。

数据规模：

| 表 | 行数 |
|---|---|
| 商户 / 用户 | 4 / 4 |
| 商品 / SKU | 8 / 16 |
| 仓库 / 批次 / 库存 | 4 / 19 / 22 |
| 采购单 / 销售单 / 合同 | 12 / 24 / 3 |
| 库存流水 | 36 |

AI 助手演示页可直接切换 `admin` / `purchase01` / `sales01` / `merchant01`，不要求密码。样本账号不对应任何真实账号，样本库仅用于本机。
