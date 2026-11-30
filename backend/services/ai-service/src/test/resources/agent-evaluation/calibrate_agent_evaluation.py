#!/usr/bin/env python3
"""生成与汇总最小 Agent 评测的人工校准记录。仅使用 Python 标准库。"""

import argparse
import json
import hashlib
from pathlib import Path


def read_json(path):
    with path.open(encoding="utf-8") as handle:
        return json.load(handle)


def read_jsonl(path):
    rows = []
    with path.open(encoding="utf-8") as handle:
        for line_number, line in enumerate(handle, 1):
            if line.strip():
                try:
                    rows.append(json.loads(line))
                except json.JSONDecodeError as error:
                    raise ValueError(f"{path}:{line_number} 不是 JSON：{error.msg}") from error
    return rows


def write_jsonl(path, rows):
    if path.exists():
        raise ValueError(f"拒绝覆盖已有文件：{path}")
    with path.open("x", encoding="utf-8") as handle:
        for row in rows:
            handle.write(json.dumps(row, ensure_ascii=False, sort_keys=True) + "\n")


def objective_state(result):
    checks = result.get("checks") or {}
    failures = list(checks.get("outcomeFailures") or []) + list(checks.get("pathFailures") or [])
    if result.get("failure"):
        failures.append(f"执行异常：{result['failure']}")
    return failures


def tool_view(call):
    """兼容旧运行记录，也展示新记录中的受控返回值或错误。"""
    output = {
        "turn": call.get("turn"),
        "tool": call.get("tool"),
        "arguments": call.get("arguments"),
        "matchedFixture": call.get("matchedFixture"),
    }
    if "returnValue" in call:
        output["returnValue"] = call["returnValue"]
    elif "result" in call:
        output["returnValue"] = call["result"]
    else:
        output["returnValue"] = "未记录"
    if "errorCode" in call:
        output["errorCode"] = call["errorCode"]
    if "errorMessage" in call:
        output["errorMessage"] = call["errorMessage"]
    return output


def export_blind(args):
    run_dir = args.run.resolve()
    metadata_path = run_dir / "metadata.json"
    cases_path = run_dir / "cases.jsonl"
    if not metadata_path.is_file() or not cases_path.is_file():
        raise ValueError("run 目录必须包含 metadata.json 和 cases.jsonl")
    metadata = read_json(metadata_path)
    source_rows = read_jsonl(cases_path)
    digest = hashlib.sha256(cases_path.read_bytes()).hexdigest()
    review_rows = []
    for row in source_rows:
        result = row.get("result")
        if not isinstance(result, dict) or not result.get("id"):
            raise ValueError("cases.jsonl 缺少 result.id")
        review_rows.append({
            "format": "agent-human-review-v1",
            "source": {
                "runDirectory": str(run_dir),
                "resultsSha256": digest,
                "runMetadata": {
                    "datasetVersion": metadata.get("datasetVersion", "未记录"),
                    "datasetSha256": metadata.get("datasetSha256", "未记录"),
                    "createdAt": metadata.get("createdAt", "未记录"),
                    "caseIds": metadata.get("caseIds", []),
                },
                "caseId": result["id"],
            },
            "reviewMaterial": {
                "set": result.get("set", "未记录"),
                "roleId": result.get("roleId", "未记录"),
                "referenceAnswer": result.get("referenceAnswer", "未记录"),
                "facts": result.get("facts", "未记录"),
                "turns": result.get("turns", []),
                "toolCalls": [tool_view(call) for call in result.get("toolCalls", [])],
                "objectiveFailures": objective_state(result),
                "performance": result.get("performance", "未记录"),
            },
            "humanReview": {
                "status": "pending",
                "taskScore": None,
                "pathScore": None,
                "verdict": "needs_followup",
                "reason": "",
                "reviewer": "",
            },
        })
    write_jsonl(args.out, review_rows)
    print(f"已生成 {len(review_rows)} 条人工盲评记录：{args.out}")


def validation_error(row):
    review = row.get("humanReview")
    if not isinstance(review, dict):
        return "缺少 humanReview"
    status = review.get("status")
    if status not in {"pending", "reviewed"}:
        return "status 只能为 pending 或 reviewed"
    scores = [review.get("taskScore"), review.get("pathScore")]
    if status == "pending":
        if any(score is not None for score in scores):
            return "pending 不能填写分数"
        return None
    if not all(type(score) is int and 0 <= score <= 2 for score in scores):
        return "reviewed 需要两个 0 到 2 的整数分数"
    if review.get("verdict") not in {"accepted", "rejected", "needs_followup"}:
        return "reviewed 的 verdict 不合法"
    if not isinstance(review.get("reason"), str) or not review["reason"].strip():
        return "reviewed 必须填写 reason"
    if not isinstance(review.get("reviewer"), str) or not review["reviewer"].strip():
        return "reviewed 必须填写 reviewer"
    return None


def summarize(args):
    rows = read_jsonl(args.review)
    if not rows:
        raise ValueError("人工盲评文件为空")
    archive = args.run / "cases.jsonl"
    digest = hashlib.sha256(archive.read_bytes()).hexdigest()
    original = {row["result"]["id"]: row for row in read_jsonl(archive)}
    if {row.get("source", {}).get("caseId") for row in rows} != original.keys():
        raise ValueError("人工记录的题目集合与指定运行不一致")
    if any(row.get("source", {}).get("resultsSha256") != digest for row in rows):
        raise ValueError("人工记录与指定运行的原始结果摘要不一致")
    seen = set()
    report = {"format": "agent-human-review-summary-v1", "reviewFile": str(args.review.resolve()),
              "caseCount": len(rows), "pending": [], "invalid": [], "objectiveFailures": [],
              "reviewed": [], "judgeComparison": []}
    for row in rows:
        source = row.get("source", {})
        case_id = source.get("caseId")
        if not isinstance(case_id, str) or not case_id or case_id in seen:
            report["invalid"].append({"caseId": case_id, "error": "caseId 缺失或重复"})
            continue
        seen.add(case_id)
        error = validation_error(row)
        if error:
            report["invalid"].append({"caseId": case_id, "error": error})
            continue
        failures = objective_state(original[case_id]["result"])
        if failures:
            report["objectiveFailures"].append({"caseId": case_id, "failures": failures})
        review = row["humanReview"]
        if review["status"] == "pending":
            report["pending"].append(case_id)
        else:
            for dimension in ("task", "path"):
                verdict = (original[case_id].get(f"{dimension}Judge") or {}).get("verdict") or {}
                judge_score = verdict.get("score")
                human_score = review[f"{dimension}Score"]
                report["judgeComparison"].append({"caseId": case_id, "dimension": dimension,
                    "human": human_score, "judge": judge_score,
                    "difference": None if judge_score is None else human_score - judge_score})
            report["reviewed"].append({"caseId": case_id, "taskScore": review["taskScore"],
                                       "pathScore": review["pathScore"], "verdict": review["verdict"],
                                       "reviewer": review["reviewer"], "reason": review["reason"],
                                       "objectiveFailure": bool(failures)})
    report["counts"] = {key: len(report[key]) for key in ("pending", "invalid", "objectiveFailures", "reviewed")}
    report["goldenApproval"] = "未记录。人工运行评分不等于黄金集审批。"
    if args.out.exists():
        raise ValueError(f"拒绝覆盖已有文件：{args.out}")
    with args.out.open("x", encoding="utf-8") as handle:
        json.dump(report, handle, ensure_ascii=False, indent=2)
        handle.write("\n")
    print(f"已生成汇总：{args.out}")


def sheet(args):
    """打印逐题打分表，便于在终端按 rubric 直接填分。"""
    rows = read_jsonl(args.review)
    if args.case:
        rows = [row for row in rows if (row.get("source") or {}).get("caseId") == args.case]
        if not rows:
            raise ValueError(f"没有该题：{args.case}")
    for row in rows:
        material = row.get("reviewMaterial") or {}
        case_id = (row.get("source") or {}).get("caseId")
        print("=" * 66)
        print(f"{case_id}  角色={material.get('roleId')}  当前={row['humanReview']['status']}")
        for turn in material.get("turns") or []:
            print(f"  问：{turn.get('question')}")
            print(f"  答：{turn.get('answer')}")
        print(f"  参考：{material.get('referenceAnswer')}")
        calls = material.get("toolCalls") or []
        if calls:
            print("  工具：" + "；".join(
                f"{call.get('tool')}({call.get('arguments')})" for call in calls))
        else:
            print("  工具：未调用")
        failures = material.get("objectiveFailures") or []
        if failures:
            print(f"  程序断言失败：{failures}")
        print(f"  事实：{str(material.get('facts'))[:300]}")
        print()


def mark(args):
    """给指定题写入人工评分，避免手工编辑 JSONL。"""
    rows = read_jsonl(args.review)
    target = [row for row in rows if (row.get("source") or {}).get("caseId") == args.case]
    if not target:
        raise ValueError(f"没有该题：{args.case}")
    review = target[0]["humanReview"]
    review["status"] = "reviewed"
    review["taskScore"] = args.task
    review["pathScore"] = args.path
    review["verdict"] = args.verdict
    review["reason"] = args.reason
    review["reviewer"] = args.reviewer
    error = validation_error(target[0])
    if error:
        raise ValueError(error)
    with args.review.open("w", encoding="utf-8") as handle:
        for row in rows:
            handle.write(json.dumps(row, ensure_ascii=False) + "\n")
    print(f"已记录 {args.case}：任务 {args.task} 分，路径 {args.path} 分，{args.verdict}")


def save(rows, path):
    with path.open("w", encoding="utf-8") as handle:
        for row in rows:
            handle.write(json.dumps(row, ensure_ascii=False) + "\n")


def review(args):
    """逐题交互打分：每题只需输入两个 0-2 的数字。"""
    rows = read_jsonl(args.review)
    total = len(rows)
    for index, row in enumerate(rows, 1):
        if row["humanReview"]["status"] != "pending":
            continue
        material = row.get("reviewMaterial") or {}
        case_id = (row.get("source") or {}).get("caseId")
        print("=" * 60)
        print(f"[{index}/{total}] {case_id}   当前身份={material.get('roleId')}")
        for turn in material.get("turns") or []:
            print(f"  问：{turn.get('question')}")
            print(f"  答：{turn.get('answer')}")
        print(f"  标准答案：{material.get('referenceAnswer')}")
        calls = material.get("toolCalls") or []
        print("  用到的工具：" + ("；".join(
            f"{c.get('tool')}({c.get('arguments')})" for c in calls) if calls else "没有调用工具"))
        failures = material.get("objectiveFailures") or []
        if failures:
            print(f"  ！程序断言失败：{failures}")
        print()
        while True:
            try:
                raw = input("  给两个数字（答案分 工具分，0/1/2），回车跳过，q 退出：").strip()
            except (EOFError, KeyboardInterrupt):
                print()
                return
            if raw == "q":
                return
            if not raw:
                break
            parts = raw.split(maxsplit=2)
            if len(parts) < 2 or not parts[0].isdigit() or not parts[1].isdigit():
                print("  要两个数字，例如：2 2")
                continue
            answer_score, tool_score = int(parts[0]), int(parts[1])
            if answer_score > 2 or tool_score > 2:
                print("  分数只能是 0、1、2")
                continue
            passed = answer_score == 2 and tool_score == 2
            row["humanReview"].update(
                status="reviewed",
                taskScore=answer_score,
                pathScore=tool_score,
                verdict="accepted" if passed else "rejected",
                reason=parts[2] if len(parts) > 2 else ("人工复核通过" if passed else "人工判定未通过"),
                reviewer=args.reviewer)
            save(rows, args.review)
            print(f"  ✓ 已记录：答案 {answer_score} 分，工具 {tool_score} 分\n")
            break
    print("本轮已完成，未打分的题保持 pending。")


def main():
    parser = argparse.ArgumentParser(description="最小 Agent 评测人工校准工具")
    sub = parser.add_subparsers(required=True)
    blind = sub.add_parser("blind", help="从一次运行结果导出不含裁判结果的人工盲评 JSONL")
    blind.add_argument("--run", type=Path, required=True)
    blind.add_argument("--out", type=Path, required=True)
    blind.set_defaults(func=export_blind)
    summary = sub.add_parser("summarize", help="校验人工填写并生成汇总 JSON")
    summary.add_argument("--run", type=Path, required=True)
    summary.add_argument("--review", type=Path, required=True)
    summary.add_argument("--out", type=Path, required=True)
    summary.set_defaults(func=summarize)
    sheet_parser = sub.add_parser("sheet", help="打印逐题打分表")
    sheet_parser.add_argument("--review", type=Path, required=True)
    sheet_parser.add_argument("--case", help="只看指定题号，例如 C09")
    sheet_parser.set_defaults(func=sheet)
    mark_parser = sub.add_parser("mark", help="给一道题写入人工评分")
    mark_parser.add_argument("--review", type=Path, required=True)
    mark_parser.add_argument("--case", required=True)
    mark_parser.add_argument("--task", type=int, choices=[0, 1, 2], required=True)
    mark_parser.add_argument("--path", type=int, choices=[0, 1, 2], required=True)
    mark_parser.add_argument("--verdict", choices=["accepted", "rejected", "needs_followup"], required=True)
    mark_parser.add_argument("--reason", required=True)
    mark_parser.add_argument("--reviewer", required=True)
    mark_parser.set_defaults(func=mark)
    review_parser = sub.add_parser("review", help="逐题交互打分，每题只输入两个数字")
    review_parser.add_argument("--review", type=Path, required=True)
    review_parser.add_argument("--reviewer", default="hh", help="评分人名字，默认 hh")
    review_parser.set_defaults(func=review)
    args = parser.parse_args()
    try:
        args.func(args)
    except (ValueError, OSError) as error:
        parser.error(str(error))


if __name__ == "__main__":
    main()
