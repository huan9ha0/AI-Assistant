package com.inventory.ai.evaluation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.inventory.ai.config.AiChatConfig;
import com.inventory.ai.diagnostics.AiDiagnosticTrace;
import com.inventory.ai.query.AnalyticsQueryTool;
import com.inventory.ai.query.BusinessQueryTool;
import com.inventory.ai.query.EnrichmentService;
import com.inventory.ai.query.McpSqlExecutor;
import com.inventory.ai.query.QueryTemplateRegistry;
import com.inventory.ai.query.SqlGuard;
import com.inventory.ai.query.SqlGuardProperties;
import com.inventory.ai.tool.KnowledgeSearchTool;
import com.inventory.common.exception.BusinessException;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;

import java.math.BigDecimal;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 评测保留正式工具、权限及 SQL 守卫，由 JDBC 替代 DBHub 传输。 */
final class AnalysisDatabase {
    static final String BOUNDARY = "正式会话、工作流、业务工具和 SQL 守卫。SQL 通过 JDBC 和项目只读账号在 MySQL 上执行，制度检索使用固定说明。";
    private static final Set<String> SOURCES = Set.of("sales_db", "purchase_db", "inventory_db", "catalog_db", "identity_db");
    private static final ObjectMapper JSON = new ObjectMapper();

    private AnalysisDatabase() { }

    static AiChatConfig config(QueryTemplateRegistry registry) {
        var executor = mock(McpSqlExecutor.class);
        when(executor.query(anyString(), anyString())).thenAnswer(call -> read(call.getArgument(0), call.getArgument(1)));
        var enrichment = new EnrichmentService(executor);
        return new AiChatConfig(mock(KnowledgeSearchTool.class),
                new BusinessQueryTool(registry, executor, enrichment),
                new AnalyticsQueryTool(new SqlGuard(executor, new SqlGuardProperties()), executor, enrichment), registry);
    }

    private static List<Map<String, Object>> read(String source, String sql) {
        if (!SOURCES.contains(source)) throw new IllegalArgumentException("评测数据源不受支持");
        try (var connection = DriverManager.getConnection(
                "jdbc:mysql://mysql:3306/" + source + "?connectTimeout=3000&socketTimeout=8000",
                "ai_investigator_ro", System.getenv("AGENT_EVAL_DB_PASSWORD"))) {
            connection.setReadOnly(true);
            try (var statement = connection.createStatement()) {
                statement.setQueryTimeout(5);
                try (var resultSet = statement.executeQuery(sql)) {
                    var columns = resultSet.getMetaData();
                    List<Map<String, Object>> rows = new ArrayList<>();
                    while (resultSet.next()) {
                        Map<String, Object> row = new LinkedHashMap<>();
                        for (int i = 1; i <= columns.getColumnCount(); i++) {
                            row.put(columns.getColumnLabel(i), resultSet.getString(i));
                        }
                        rows.add(row);
                    }
                    return rows;
                }
            }
        } catch (SQLException error) {
            throw new BusinessException(400, "评测 MySQL 查询失败：" + error.getMessage());
        }
    }

    static ToolCallback record(ToolCallback delegate, List<MinimalAgentEvaluationIT.ToolCall> calls,
                               List<MinimalAgentEvaluationIT.TurnResult> turns) {
        return new ToolCallback() {
            @Override
            public ToolDefinition getToolDefinition() {
                return delegate.getToolDefinition();
            }

            @Override
            public String call(String args) {
                String tool = getToolDefinition().name();
                int turn = turns.size() + 1;
                try {
                    String result = tool.equals("search_knowledge")
                            ? "评测口径：使用提问明确的时间、范围与计算方式；数据不能支持的原因不要推断。"
                            : delegate.call(args);
                    calls.add(new MinimalAgentEvaluationIT.ToolCall(turn, tool, args, true, result, null, null));
                    return result;
                } catch (RuntimeException error) {
                    int code = error instanceof BusinessException business ? business.getCode() : 500;
                    calls.add(new MinimalAgentEvaluationIT.ToolCall(turn, tool, args, true, null, code, error.getMessage()));
                    throw error;
                }
            }
        };
    }

    record Plan(boolean requiresSkill, List<Stage> stages) {
        void verify(List<MinimalAgentEvaluationIT.ToolCall> calls, AiDiagnosticTrace.Trace trace, List<String> errors) {
            if (calls.stream().noneMatch(call -> call.tool().equals("query_analytics") && call.returnValue() != null)) {
                errors.add("没有成功执行自主生成的 SQL");
            }
            if (requiresSkill) {
                long loaded = trace.events().stream().filter(event -> "agent.skill.loaded".equals(event.type())
                                && "data-analysis".equals(event.fields().get("id")))
                        .mapToLong(AiDiagnosticTrace.Event::sequence).findFirst().orElse(Long.MAX_VALUE);
                long firstQuery = trace.events().stream().filter(event -> "agent.tool.request".equals(event.type())
                                && "query_analytics".equals(event.fields().get("tool")))
                        .mapToLong(AiDiagnosticTrace.Event::sequence).findFirst().orElse(Long.MAX_VALUE);
                if (loaded >= firstQuery) errors.add("未在首个自主查询前加载 data-analysis");
            }
            int index = 0;
            for (var call : calls) {
                if (index < stages.size() && stages.get(index).matches(call)) index++;
            }
            if (index != stages.size()) errors.add("第 " + (index + 1) + " 步缺少与原始数据吻合的查询结果或下钻范围");
        }
    }

    record Stage(String source, List<BigDecimal> values, List<String> markers, String argumentPattern) {
        boolean matches(MinimalAgentEvaluationIT.ToolCall call) {
            if (call.returnValue() == null || !source.equals(sourceOf(call))) return false;
            String arguments = call.arguments();
            try {
                if ("query_analytics".equals(call.tool())) arguments = JSON.readTree(arguments).path("sql").asText();
            } catch (java.io.IOException error) {
                return false;
            }
            String result = call.returnValue().replace(",", "");
            return (argumentPattern == null || Pattern.matches(argumentPattern, arguments))
                    && markers.stream().allMatch(result::contains)
                    && values.stream().allMatch(value -> containsNumber(result, value));
        }

        private static String sourceOf(MinimalAgentEvaluationIT.ToolCall call) {
            if ("query_purchase_in_transit".equals(call.tool())) return "purchase_db";
            if (!"query_analytics".equals(call.tool())) return "";
            try {
                return JSON.readTree(call.arguments()).path("source").asText().trim().toLowerCase(java.util.Locale.ROOT);
            } catch (java.io.IOException e) {
                return "";
            }
        }

        private static boolean containsNumber(String result, BigDecimal value) {
            var matcher = Pattern.compile("(?<![\\d.])-?\\d+(?:\\.\\d+)?(?![\\d.])").matcher(result);
            while (matcher.find()) {
                if (new BigDecimal(matcher.group()).compareTo(value) == 0) return true;
            }
            return false;
        }
    }
}
