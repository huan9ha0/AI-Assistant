#!/bin/sh
# 创建知识 RAG 索引（inventory-knowledge）。
# 应用侧配置 initialize-schema=false，因为自动建索引会丢失 content 的 IK 分词配置；
# 因此索引 mapping 必须由部署侧预建，本脚本即承担该职责，可重复执行。
set -eu

ES_URL="${ES_URL:-http://elasticsearch:9200}"
INDEX_NAME="${ELASTICSEARCH_INDEX_NAME:-inventory-knowledge}"
DIMENSIONS="${EMBEDDING_DIMENSIONS:-1024}"

echo "等待 Elasticsearch 就绪: ${ES_URL}"
i=0
while [ "$i" -lt 60 ]; do
  if curl -fsS "${ES_URL}/_cluster/health?wait_for_status=yellow&timeout=2s" >/dev/null 2>&1; then
    break
  fi
  i=$((i + 1))
  sleep 2
done

if curl -fsS "${ES_URL}/${INDEX_NAME}" >/dev/null 2>&1; then
  echo "索引已存在，跳过: ${INDEX_NAME}"
  exit 0
fi

echo "创建索引: ${INDEX_NAME} (dims=${DIMENSIONS})"
curl -fsS -X PUT "${ES_URL}/${INDEX_NAME}" -H 'Content-Type: application/json' -d @- <<EOF
{
  "mappings": {
    "properties": {
      "content": {
        "type": "text",
        "analyzer": "ik_max_word",
        "search_analyzer": "ik_smart"
      },
      "embedding": {
        "type": "dense_vector",
        "dims": ${DIMENSIONS},
        "index": true,
        "similarity": "cosine"
      },
      "metadata": {
        "type": "object",
        "dynamic": true
      }
    }
  }
}
EOF
echo
echo "索引创建完成: ${INDEX_NAME}"

# 验证分词器已生效（IK 插件安装成功才会有中文分词结果）
echo "验证 IK 分词:"
curl -fsS -X POST "${ES_URL}/${INDEX_NAME}/_analyze" -H 'Content-Type: application/json' \
  -d '{"analyzer":"ik_max_word","text":"库存调拨盘点规则"}' | head -c 400
echo
