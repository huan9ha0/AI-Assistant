# 人工校准

运行一次 Agent 评测后，导出不含模型裁判结果的人工盲评文件：

```bash
python3 backend/services/ai-service/src/test/resources/agent-evaluation/calibrate_agent_evaluation.py blind \
  --run backend/services/ai-service/target/minimal-agent-evaluation/<run-id> \
  --out /tmp/<run-id>-human-review.jsonl
```

逐行填写 `humanReview`：

- `status` 从 `pending` 改为 `reviewed`。
- `taskScore` 和 `pathScore` 均为 0、1、2。任务分评最终回答，路径分评工具选择、参数与顺序。
- `verdict` 填 `accepted`、`rejected` 或 `needs_followup`。
- `reason` 和 `reviewer` 必填。

导出汇总：

```bash
python3 backend/services/ai-service/src/test/resources/agent-evaluation/calibrate_agent_evaluation.py summarize \
  --run backend/services/ai-service/target/minimal-agent-evaluation/<run-id> \
  --review /tmp/<run-id>-human-review.jsonl \
  --out /tmp/<run-id>-human-summary.json
```

`objectiveFailures` 表示程序断言失败。即使人工填写了评分，也不会被汇总为无客观失败。`pending`、格式错误和已完成的评分会分别统计。人工运行评分用于校准一次具体运行。黄金候选题是否升级为黄金集，需要另行审批并更新题集版本，工具不会自动标记批准。

人工与模型使用同一份[评分原文](rubric.md)。任务复核先看问题、答案与参考事实，再用工具返回值和轨迹评路径。

汇总用原始运行的 SHA-256 对齐盲评记录，从原始结果读取程序失败和裁判分数。差值是人工分减裁判分，裁判未评分用空值表示。对有分歧的题，回看证据，记录采用的人工结论及理由。升级黄金集时还应核查题目、参考答案和数据出处，并在题集版本中记录人工审批。

数据库题的评审事实从绑定的快照行加载。更新 `snapshot.expected` 后，先复核受影响的参考答案、工具回包及程序断言，再更新题集中的 `snapshotSha256` 与版本号。到期和呆滞题使用 2026-11-29 的固定观察日。
