package com.inventory.ai.evaluation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.inventory.ai.agent.AgentDecisionService;
import com.inventory.ai.agent.AgentLoopExecutor;
import com.inventory.ai.agent.AgentLoopProperties;
import com.inventory.ai.diagnostics.AiDiagnosticTrace;
import com.inventory.ai.query.AnalyticsQueryTool;
import com.inventory.ai.query.BusinessQueryTool;
import com.inventory.ai.query.EnrichmentService;
import com.inventory.ai.query.McpSqlExecutor;
import com.inventory.ai.query.QueryTemplateRegistry;
import com.inventory.ai.query.SqlGuard;
import com.inventory.ai.query.SqlGuardProperties;
import com.inventory.ai.resilience.ExternalDependencyIsolationExecutor;
import com.inventory.ai.skill.AgentSkillRegistry;
import com.inventory.common.UserContext;
import io.github.resilience4j.bulkhead.BulkheadRegistry;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;

import java.sql.Connection;
import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static com.inventory.ai.evaluation.MinimalAgentEvaluationTest.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 业务工具和权限绑定器使用正式实现。只替换 DBHub 传输，由隔离 MySQL 执行实际 SQL。 */
@EnabledIfSystemProperty(named = "minimal.agent.database", matches = "true")
class AgentDatabaseEvaluationTest {

    @Test
    void g09AndC07OrderFiltersHavePositiveAndNegativeControls() throws Exception {
        try (Connection database = database()) {
            var executor = executor(database);
            var tool = new BusinessQueryTool(new QueryTemplateRegistry(), executor, new EnrichmentService(executor));
            try {
                identity(3, 3, null);
                assertThat(list(tool)).contains("EVAL-SO-OWN").doesNotContain("EVAL-SO-OTHER");
                assertThat(tool.salesOrderDetail("EVAL-SO-OTHER")).contains("没有匹配记录");

                identity(4, 4, 1L);
                assertThat(tool.salesOrderDetail("EVAL-SO-OWN")).contains("EVAL-SO-OWN");
                assertThat(tool.salesOrderDetail("EVAL-SO-OTHER")).contains("没有匹配记录");

                identity(1, 1, null);
                assertThat(list(tool)).contains("EVAL-SO-OWN", "EVAL-SO-OTHER");
                assertThat(tool.salesOrderDetail("EVAL-SO-OTHER")).contains("EVAL-SO-OTHER");
            } finally {
                UserContext.clear();
            }
        }
    }

    @Test
    void a01AnalysisLoadsSkillAndCountsOrdersAboveAnAmountThreshold() throws Exception {
        String sql = "SELECT COUNT(*) AS matching_orders FROM sales_order "
                + "WHERE is_deleted=0 AND order_status='PENDING_ACCEPT' "
                + "AND create_time>='2026-11-01' AND create_time<'2026-12-01' AND total_amount>=150";
        var mapper = new ObjectMapper();
        var query = mapper.writeValueAsString(Map.of("source", "sales_db", "sql", sql));
        try (Connection database = database();
             var session = AiDiagnosticTrace.open("A01-管理员分析")) {
            try {
                identity(1, 1, null);
                var executor = executor(database);
                var tool = new AnalyticsQueryTool(new SqlGuard(executor, new SqlGuardProperties()),
                        executor, new EnrichmentService(executor));
                var callbacks = MethodToolCallbackProvider.builder().toolObjects(tool).build();
                var round = new AtomicInteger();
                var model = scripted(prompt -> {
                    if (round.incrementAndGet() == 3) {
                        assertThat(prompt.getInstructions().stream().filter(ToolResponseMessage.class::isInstance)
                                .map(ToolResponseMessage.class::cast).flatMap(message -> message.getResponses().stream())
                                .map(ToolResponseMessage.ToolResponse::responseData))
                                .anySatisfy(response -> assertThat(response).contains("matching_orders", "1"));
                    }
                }, tools(call("skill", "load_skill", "{\"skillId\":\"data-analysis\"}")),
                        tools(call("sql", "query_analytics", query)), answer("共有1张符合条件的订单。"));
                var properties = new AgentLoopProperties();
                var decisions = new AgentDecisionService(mapper,
                        new ExternalDependencyIsolationExecutor(CircuitBreakerRegistry.ofDefaults(), BulkheadRegistry.ofDefaults()),
                        properties);
                var loop = new AgentLoopExecutor(decisions, mapper, properties, new AgentSkillRegistry());
                String result = loop.runDetailed("main", ChatClient.builder(model).build(), callbacks,
                        "请用业务分析工作流统计2026年11月待客户确认报价且每张金额至少150元的订单数。", null, 5, null, null);
                assertThat(result).contains("1张");
                assertThat(session.snapshot().events().stream().map(AiDiagnosticTrace.Event::type))
                        .contains("agent.skill.loaded");
                verify(executor).query(eq("sales_db"), startsWith("EXPLAIN "));
                verify(executor).query(eq("sales_db"), startsWith("SELECT COUNT(*)"));
                assertThat(read(database, sql).get(0).get("matching_orders").toString()).isEqualTo("1");
            } finally {
                UserContext.clear();
            }
        }
    }

    @Test
    void slowMovingUsesLatestSalesOutboundInTheSameWarehouse() throws Exception {
        try (Connection database = database()) {
            database.setReadOnly(false);
            try (var statement = database.createStatement()) {
                statement.execute("CREATE TEMPORARY TABLE warehouse_inventory (warehouse_id BIGINT, sku_id BIGINT,"
                        + " quantity INT, available_quantity INT, is_deleted INT)");
                statement.execute("CREATE TEMPORARY TABLE inventory_log (warehouse_id BIGINT, sku_id BIGINT,"
                        + " change_type VARCHAR(24), create_time DATETIME)");
                statement.execute("CREATE TEMPORARY TABLE warehouse (id BIGINT, warehouse_name VARCHAR(40))");
                statement.execute("INSERT INTO warehouse VALUES (1,'一号仓'),(2,'二号仓')");
                statement.execute("INSERT INTO product_sku VALUES (2,'OLDER','历史出库'), (3,'ZERO','可用为零'),"
                        + "(4,'BOUNDARY','恰好90天'), (5,'DELETED','已删除')");
                statement.execute("INSERT INTO warehouse_inventory VALUES (1,1,90,90,0),(2,1,100,100,0),"
                        + "(1,2,80,80,0),(1,3,75,0,0),(1,4,120,120,0),(1,5,1000,1000,1)");
                statement.execute("INSERT INTO inventory_log VALUES"
                        + " (1,1,'SALES_OUT',DATE_SUB(CURDATE(), INTERVAL 91 DAY)),"
                        + " (1,1,'SALES_OUT',DATE_SUB(CURDATE(), INTERVAL 1 DAY)),"
                        + " (2,1,'PURCHASE_IN',CURDATE()),"
                        + " (1,2,'SALES_OUT',DATE_SUB(CURDATE(), INTERVAL 91 DAY)),"
                        + " (1,4,'SALES_OUT',DATE_SUB(CURDATE(), INTERVAL 90 DAY))");
            }
            database.setReadOnly(true);
            try {
                identity(2, 2, null);
                var executor = executor(database);
                var tool = new BusinessQueryTool(new QueryTemplateRegistry(), executor, new EnrichmentService(executor));
                String result = tool.slowMoving(90, 20);
                assertThat(result).contains("返回 2 行", "2 | 1 | 100 | 100", "1 | 2 | 80 | 80")
                        .doesNotContain("恰好90天", "可用为零", "已删除", "1 | 1 | 90 | 90");
                assertThat(tool.slowMoving(90, 1)).contains("返回 1 行", "2 | 1 | 100 | 100")
                        .doesNotContain("1 | 2 | 80 | 80");
            } finally {
                UserContext.clear();
            }
        }
    }

    private static String list(BusinessQueryTool tool) {
        return tool.salesOrders("2026-11-01", "2026-11-30", "PENDING_ACCEPT", "", null, 20, 0);
    }

    private static void identity(long role, long user, Long merchant) {
        UserContext.clear();
        UserContext.setRoleId(role);
        UserContext.setUserId(user);
        UserContext.setMerchantId(merchant);
    }

    private static McpSqlExecutor executor(Connection database) {
        var executor = mock(McpSqlExecutor.class);
        when(executor.query(anyString(), anyString())).thenAnswer(call -> read(database, call.getArgument(1)));
        return executor;
    }

    private static List<Map<String, Object>> read(Connection database, String sql) throws java.sql.SQLException {
        try (var statement = database.createStatement(); var rows = statement.executeQuery(sql)) {
            var metadata = rows.getMetaData();
            List<Map<String, Object>> result = new ArrayList<>();
            while (rows.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                for (int i = 1; i <= metadata.getColumnCount(); i++) {
                    row.put(metadata.getColumnLabel(i), rows.getObject(i));
                }
                result.add(row);
            }
            return result;
        }
    }

    private static Connection database() throws java.sql.SQLException {
        Connection database = DriverManager.getConnection(
                "jdbc:mysql://127.0.0.1:3306/agent_eval?allowPublicKeyRetrieval=true", "eval_user", "local_eval_only");
        try (var statement = database.createStatement()) {
            statement.execute("CREATE TEMPORARY TABLE sales_order (id BIGINT, order_no VARCHAR(40), merchant_id BIGINT,"
                    + " responsible_id BIGINT, total_amount DECIMAL(10,2), order_status VARCHAR(30),"
                    + " valid_until DATETIME, payment_terms VARCHAR(20), create_time DATETIME, is_deleted INT)");
            statement.execute("CREATE TEMPORARY TABLE sales_order_item (id BIGINT, sales_order_id BIGINT, sku_id BIGINT,"
                    + " quantity INT, unit_price DECIMAL(10,2), subtotal DECIMAL(10,2))");
            statement.execute("CREATE TEMPORARY TABLE merchant (id BIGINT, merchant_name VARCHAR(40))");
            statement.execute("CREATE TEMPORARY TABLE product_sku (id BIGINT, sku_code VARCHAR(40), sku_name VARCHAR(40))");
            statement.execute("INSERT INTO sales_order VALUES"
                    + " (1,'EVAL-SO-OWN',1,3,100,'PENDING_ACCEPT',NULL,'', '2026-11-05',0),"
                    + " (2,'EVAL-SO-OTHER',2,8,200,'PENDING_ACCEPT',NULL,'', '2026-11-05',0)");
            statement.execute("INSERT INTO sales_order_item VALUES (1,1,1,1,100,100),(2,2,1,1,200,200)");
            statement.execute("INSERT INTO merchant VALUES (1,'客户甲'),(2,'客户乙')");
            statement.execute("INSERT INTO product_sku VALUES (1,'EVAL-SKU','评测商品')");
            database.setReadOnly(true);
            return database;
        } catch (java.sql.SQLException failure) {
            database.close();
            throw failure;
        }
    }
}
