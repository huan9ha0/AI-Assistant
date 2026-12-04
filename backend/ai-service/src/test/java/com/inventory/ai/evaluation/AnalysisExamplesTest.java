package com.inventory.ai.evaluation;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.ai.chat.model.ChatResponse;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static com.inventory.ai.evaluation.MinimalAgentEvaluationTest.*;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 用已审核的参考查询验证五题的数据及评分线路，不调用外部模型。 */
@EnabledIfSystemProperty(named = "minimal.agent.analysis.local", matches = "true")
class AnalysisExamplesTest {
    private static final ObjectMapper JSON = new ObjectMapper();

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"A01"})
    void referenceQueriesPassAgainstProjectDatabase(String id) throws Exception {
        var item = MinimalAgentEvaluationIT.select(MinimalAgentEvaluationIT.dataset().cases(), id).get(0);
        var response = new ArrayList<ChatResponse>();
        if (item.analysis().requiresSkill()) {
            response.add(tools(call("skill", "load_skill", "{\"skillId\":\"data-analysis\"}")));
        }
        int index = 0;
        for (Query query : referenceQueries(id)) {
            response.add(tools(call("sql-" + (++index), "query_analytics",
                    JSON.writeValueAsString(Map.of("source", query.source(), "sql", query.sql())))));
        }
        response.add(answer(item.referenceAnswer()));
        var result = MinimalAgentEvaluationIT.execute(scripted(prompt -> {}, response.toArray(ChatResponse[]::new)), item);
        assertTrue(result.checks().passed(), () -> result.checks() + "；SQL 返回：" + result.toolCalls());
    }

    private static List<Query> referenceQueries(String id) {
        if (!"A01".equals(id)) throw new IllegalArgumentException(id);
        // 销售与采购分属两个数据源，无法一条语句关联；各查一次状态汇总即可支撑总结与异常判断
        return List.of(
                new Query("sales_db", """
                        SELECT order_status, COUNT(*) AS orders, SUM(total_amount) AS amount
                        FROM sales_order
                        WHERE is_deleted=0 AND create_time>='2026-10-29' AND create_time<'2026-11-30'
                        GROUP BY order_status ORDER BY amount DESC
                        """.strip()),
                new Query("purchase_db", """
                        SELECT order_status, COUNT(*) AS orders, SUM(total_amount) AS amount
                        FROM purchase_order
                        WHERE is_deleted=0 AND create_time>='2026-10-29' AND create_time<'2026-11-30'
                        GROUP BY order_status ORDER BY amount DESC
                        """.strip()));
    }

    private record Query(String source, String sql) { }
}
