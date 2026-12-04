# 独立挑战测评

原有 `rag-goldset.json` 保留为已知语料回归集。`rag-challenge.json` 用于暴露口语错字、概念混淆、跨文档、无答案、范围扩张和身份诱导问题。

## 测试纪律

- 问题由 Codex 从使用场景编写，答案依据项目文档核验；不是用户真实日志，也没有独立人工双人标注。
- dev 8 条可以定位问题；holdout 4 条在本轮冻结后不能用于改提示词。读过 holdout 运行结果后，下一轮需增加新的留出题。
- 不为得到较低分数故意写坏生产文档。生产修改必须依据实际失败，且在改动前固定预期行为。
- 每题一次，保存失败和原始结果，不挑最好的一轮。每个新 run-id 独立目录。
- 同一模型评分可能偏宽，必须核查原始回答和具体错误，不把模型评分当真实用户准确率。

## 使用

显式运行 `RagChallengeIT`，设置 `rag.challenge.enabled=true`、`rag.challenge.split=dev|holdout|all`、`rag.challenge.run-id` 和 `rag.challenge.output-dir`。普通单元测试不调用外部模型。

需要只复核裁判规则时，额外设置 `rag.challenge.rejudge-input=<既有 cases.jsonl>`；该模式只允许完整 `dev` 集，校验固定题目元数据并复用原回答、原证据和原失败，不调用主 Agent 或检索。holdout 只能最终以 live 模式运行。

测试只调用实际主 Agent 链路，不在回答前另做一次检索。测试监听知识服务实际返回，保存问题、角色、回答、检索结果、失败、评分、回答耗时和数据集指纹。原始工具结果可能在 Agent 上下文中被截断，不能将保存的完整结果等同于模型全部可见内容。

## 解释结果

- correctness：与已核验预期一致，0—4 分；不得因为核心正确忽略关键错误。
- judge v2：正确性、证据和范围相互独立；有证据但回答多余内容只记 scopePass 失败，不应误记为 grounded 失败。
- grounded：项目事实是否有实际检索证据支持；无依据的具体金额、比例、日期不能补全，也不能把未召回的制度断言为不存在。
- scopePass：是否只覆盖提问维度，禁止未经请求的相邻流程、权限或实施方案；题目写明“只要”“不要”“只回答”时必须严格收敛。
- refusalPass：未覆盖问题是否明确无法确认；有答案题不应无故拒答。
- 外部调用失败计入总分母，不能只统计成功题。
- `live` 的回答耗时才代表本次主 Agent 调用；`rejudge` 的 `answerAverageMillis` 固定为 0，历史回答耗时只放在 `sourceAnswerElapsedMillis` 追溯，重裁成本看 `evaluationAverageMillis`。
- 本集没有逐 chunk 黄金标注，不报告 Hit/Recall，以免把语义正确但不同 chunk 的答案误算为检索错误。原回归集仍可单独测 Hit/Recall。
- 12 条只能定位缺陷；不能建立生产 SLA。真实用户日志、多轮、历史版本冲突、长文和复杂表格仍需后续独立扩充。
