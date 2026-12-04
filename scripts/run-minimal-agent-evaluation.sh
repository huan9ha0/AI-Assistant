#!/usr/bin/env bash
set -euo pipefail

usage() {
  cat <<'EOF'
用法：scripts/run-minimal-agent-evaluation.sh [check|data-check|db-test|context-run|analysis-check|analysis-run|run] [选项]

check（默认）使用模拟模型检查运行器和评分断言。run 使用真实模型。固定工具回包，不启动业务服务、
不连接真实业务库、不写数据库。结果仍需人工校准，未校准 rubric 不代表黄金集通过。
Maven/JDK 只在 Docker 容器中运行。

analysis-check 用参考查询在项目 MySQL 复核 A03–A07，不调用外部模型。
analysis-run 使用只读 MySQL 和真实模型，只运行 A03–A07；先启动项目 mysql。
context-run 使用真实模型验证五轮对话压缩后的记忆。
db-test 使用隔离 MySQL 执行真实权限过滤和管理员分析测试。
data-check 只读复核现有 MySQL 快照与角色。运行前启动本项目 mysql 服务。
选项：--case-ids ID1,ID2 仅运行指定题目；--judge 启用可选 LLM judge（run）；
--run-id ID 指定结果标识；-h/--help 显示帮助。
环境变量：DEEPSEEK_API_KEY（run、analysis-run 和 context-run 需要，不写入报告或日志）。
EVAL_MAX_TURN_MS / EVAL_MAX_TURN_TOKENS 可覆盖每轮 Agent 预算，初值为 15000 毫秒 / 30000 Token。
每道语义题最多增加两次裁判请求，确定性答案只评路径。报告位于
backend/ai-service/target/minimal-agent-evaluation/<run-id>/report.md。
人工校准时先按 0–2 独立填写任务分与路径分，再比较裁判建议并记录分歧。
EOF
}

mode=check
case_ids=""
judge=false
run_id="minimal-$(date +%Y%m%d-%H%M%S)"
if [[ $# -gt 0 && "$1" != -* ]]; then mode=$1; shift; fi
[[ "$mode" == "check" || "$mode" == "run" || "$mode" == "data-check" || "$mode" == "db-test" || "$mode" == "context-run" || "$mode" == "analysis-run" || "$mode" == "analysis-check" ]] || { echo "错误：模式必须是 check、data-check、db-test、context-run 或 run" >&2; exit 2; }
while [[ $# -gt 0 ]]; do
  case "$1" in
    --case-ids) [[ $# -ge 2 && "$2" != -* ]] || { echo "错误：--case-ids 需要值" >&2; exit 2; }; case_ids=$2; shift 2 ;;
    --judge) judge=true; shift ;;
    --run-id) [[ $# -ge 2 && "$2" != -* ]] || { echo "错误：--run-id 需要值" >&2; exit 2; }; run_id=$2; shift 2 ;;
    -h|--help) usage; exit 0 ;;
    *) echo "错误：未知参数 $1" >&2; usage >&2; exit 2 ;;
  esac
done
[[ "$run_id" =~ ^[A-Za-z0-9._-]+$ ]] || { echo "错误：run-id 不合法" >&2; exit 2; }
if [[ "$mode" != "run" && "$mode" != "analysis-run" && "$judge" == "true" ]]; then echo "错误：--judge 只支持 run 模式" >&2; exit 2; fi
if [[ "$mode" != "run" && "$mode" != "analysis-run" && -n "$case_ids" ]]; then echo "错误：仅 run 模式支持 --case-ids" >&2; exit 2; fi
if [[ ( "$mode" == "run" || "$mode" == "context-run" || "$mode" == "analysis-run" ) && -z "${DEEPSEEK_API_KEY:-}" ]]; then echo "错误：此模式需要 DEEPSEEK_API_KEY" >&2; exit 2; fi
[[ "$run_id" != "." && "$run_id" != ".." && "$run_id" != *"/"* && "$run_id" != *".."* ]] || { echo "错误：run-id 不合法" >&2; exit 2; }

repo_root=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
compose=(docker compose -f "$repo_root/infra/compose.yaml")
if [[ -f "$repo_root/.env" ]]; then compose+=(--env-file "$repo_root/.env"); fi
if [[ "$mode" == "data-check" ]]; then
  [[ -z "$case_ids" && "$judge" == false ]] || { echo "data-check 校验全部快照，不使用裁判" >&2; exit 2; }
  data="$repo_root/backend/ai-service/src/test/resources/agent-evaluation"
  tmp=$(mktemp)
  trap 'rm -f "$tmp"' EXIT
  compose_mysql=("${compose[@]}" exec -T mysql)
  "${compose_mysql[@]}" sh -c 'MYSQL_PWD="$AI_INVESTIGATOR_DB_PASSWORD" exec mysql --default-character-set=utf8mb4 -uai_investigator_ro -BN' < "$data/snapshot.sql" > "$tmp"
  diff -u "$data/snapshot.expected" "$tmp"
  "${compose_mysql[@]}" sh -c 'MYSQL_PWD="$SERVICE_DB_PASSWORD" exec mysql -uidentity_user -BN' < "$data/identities.sql" > "$tmp"
  diff -u "$data/identities.expected" "$tmp"
  echo "业务数据和身份快照均与数据库一致"
  exit 0
fi
props=("-Dtest=MinimalAgentEvaluationTest,AgentContextStabilityTest")
if [[ "$mode" == "run" || "$mode" == "analysis-run" ]]; then
  props=("-Dtest=MinimalAgentEvaluationIT" "-Dminimal.agent.enabled=true" "-Dminimal.agent.run-id=${run_id}")
  if [[ -n "$case_ids" ]]; then props+=("-Dminimal.agent.case-ids=${case_ids}"); fi
  props+=("-Dminimal.agent.judge=${judge}"
    "-Dminimal.agent.max-turn-ms=${EVAL_MAX_TURN_MS:-15000}"
    "-Dminimal.agent.max-turn-tokens=${EVAL_MAX_TURN_TOKENS:-30000}")
  if [[ "$mode" == "analysis-run" ]]; then props+=("-Dminimal.agent.analysis=true"); fi
fi
if [[ "$mode" == "analysis-check" || "$mode" == "analysis-run" ]]; then
  export AGENT_EVAL_DB_PASSWORD
  AGENT_EVAL_DB_PASSWORD=$("${compose[@]}" exec -T mysql \
    sh -c 'printf %s "$AI_INVESTIGATOR_DB_PASSWORD"')
  [[ -n "$AGENT_EVAL_DB_PASSWORD" ]] || { echo "缺少项目数据库只读账号密码" >&2; exit 2; }
fi
if [[ "$mode" == "analysis-check" ]]; then
  props=("-Dtest=AnalysisExamplesTest" "-Dminimal.agent.analysis.local=true")
fi

docker_args=(run --rm -e MAVEN_CONFIG=/tmp/maven
  -e "HOST_UID=$(id -u)" -e "HOST_GID=$(id -g)"
  -v "${repo_root}:/workspace" -v ai-m2:/tmp/maven -w /workspace
)
if [[ "$mode" == "db-test" ]]; then
  db_id=$(docker run -d --rm --network none -e MYSQL_RANDOM_ROOT_PASSWORD=yes \
    -e MYSQL_DATABASE=agent_eval -e MYSQL_USER=eval_user -e MYSQL_PASSWORD=local_eval_only mysql:8.0)
  trap 'docker stop "$db_id" >/dev/null' EXIT
  for ((retry=0; retry<45; retry++)); do
    if docker exec "$db_id" sh -c 'MYSQL_PWD="$MYSQL_PASSWORD" mysql -h127.0.0.1 -u"$MYSQL_USER" "$MYSQL_DATABASE" -e "SELECT 1"' >/dev/null 2>&1; then
      break
    fi
    sleep 2
  done
  ((retry < 45)) || { echo "隔离 MySQL 启动超时" >&2; exit 1; }
  docker_args+=(--network "container:$db_id")
  props=("-Dtest=AgentDatabaseEvaluationTest" "-Dminimal.agent.database=true")
fi
if [[ "$mode" == "context-run" ]]; then
  props=("-Dtest=AgentContextStabilityTest#liveModelAlsoRetainsFirstSkuAfterCompression" "-Dai.evaluation.live=true")
fi
if [[ "$mode" == "analysis-run" || "$mode" == "analysis-check" ]]; then docker_args+=( --network inventory-ai-net -e AGENT_EVAL_DB_PASSWORD ); fi
if [[ "$mode" == "run" || "$mode" == "context-run" || "$mode" == "analysis-run" ]]; then docker_args+=( -e DEEPSEEK_API_KEY ); fi
docker_args+=(
  maven:3.9-eclipse-temurin-17 sh -c
  'mvn -B -Dmaven.repo.local=/tmp/maven/repository "$@"; status=$?; find /workspace/backend -type d -name target -prune -exec chown -R "${HOST_UID}:${HOST_GID}" {} + 2>/dev/null || true; exit "$status"'
  eval)
docker_args+=("-pl" "backend/ai-service" "-am" "test" "-Dsurefire.failIfNoSpecifiedTests=false" "${props[@]}")
echo "在 Docker 中运行最小 Agent 评测：模式=${mode}，run-id=${run_id}"
docker "${docker_args[@]}"
