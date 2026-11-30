package com.inventory.ai.config;

import com.inventory.ai.service.KnowledgeService;
import com.inventory.ai.tool.KnowledgeSearchTool;
import com.inventory.ai.query.AnalyticsQueryTool;
import com.inventory.ai.query.BusinessQueryTool;
import com.inventory.ai.query.EnrichmentService;
import com.inventory.ai.query.McpSqlExecutor;
import com.inventory.ai.query.QueryTemplateRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.ai.mcp.SyncMcpToolCallbackProvider;
import org.springframework.ai.tool.ToolCallback;
import com.inventory.common.RoleConstants;
import com.inventory.common.UserContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.tool.ToolCallbackProvider;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AiChatConfigTest {

    private final ToolCallbackProvider tools = createConfig().mainAgentTools();

    @AfterEach
    void clearIdentity() {
        UserContext.clear();
    }

    @Test
    void shouldExposeOnlyCustomerSafeToolsToMerchantUser() {
        UserContext.setRoleId(RoleConstants.MERCHANT_USER);

        // 商户只应看到自己的订单、订单明细、销售汇总与商品目录；
        // 采购单、合同等工具不进入 tools 数组，模型无从调用。
        assertEquals(Set.of(
                "query_product_catalog", "query_sales_summary",
                "query_sales_orders", "query_sales_order_detail",
                "search_knowledge"), toolNames());
    }

    @Test
    void shouldKeepInternalToolsWithinTheirRoleBoundaries() {
        UserContext.setRoleId(RoleConstants.PURCHASE_ADMIN);
        Set<String> purchase = toolNames();
        assertTrue(purchase.contains("query_purchase_orders"));
        assertFalse(purchase.contains("query_analytics"), "采购不应看到受控分析工具");
        // 备货所需的需求量应通过聚合查询获得，不逐单查看客户、金额与订单号
        assertFalse(purchase.contains("query_sales_orders"), "采购不应看到销售订单列表");
        assertFalse(purchase.contains("query_sales_summary"), "采购不应看到按客户拆分的销售额");
        assertFalse(purchase.contains("query_contract_list"), "采购无权查看合同");

        UserContext.setRoleId(RoleConstants.SALES);
        Set<String> sales = toolNames();
        assertTrue(sales.containsAll(Set.of("query_sales_orders", "query_contract_list")));
        assertFalse(sales.contains("query_analytics"));
        assertFalse(sales.contains("query_purchase_orders"), "销售无权查看采购单");

        UserContext.setRoleId(RoleConstants.SYSTEM_ADMIN);
        Set<String> system = toolNames();
        assertTrue(system.containsAll(Set.of("query_purchase_orders", "query_sales_orders",
                "query_contract_list", "query_analytics")));
    }

    @Test
    void shouldFailClosedWhenTrustedRoleIsMissing() {
        assertTrue(toolNames().isEmpty());
    }

    private Set<String> toolNames() {
        return Arrays.stream(tools.getToolCallbacks())
                .map(callback -> callback.getToolDefinition().name())
                .collect(Collectors.toSet());
    }

    private BusinessQueryTool businessQueryTool() {
        SyncMcpToolCallbackProvider provider = mock(SyncMcpToolCallbackProvider.class);
        when(provider.getToolCallbacks()).thenReturn(new ToolCallback[0]);
        McpSqlExecutor executor = new McpSqlExecutor(provider, new ObjectMapper());
        return new BusinessQueryTool(new QueryTemplateRegistry(), executor,
                new EnrichmentService(executor));
    }

    private AiChatConfig createConfig() {
        return new AiChatConfig(
                new KnowledgeSearchTool(mock(KnowledgeService.class)),
                businessQueryTool(),
                mock(AnalyticsQueryTool.class),
                new QueryTemplateRegistry()
        );
    }
}
