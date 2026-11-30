package com.inventory.ai.query;

import com.inventory.common.RoleConstants;
import org.junit.jupiter.api.Test;
import org.springframework.ai.tool.annotation.Tool;

import java.util.Arrays;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 预设查询与工具方法的一致性校验。
 *
 * <p>工具注册时按 {@code query_<queryId>} 前缀反推查询 id 再做角色过滤，
 * 因此两边必须严格一一对应：YAML 加了查询但没写工具，该查询永远不可达；
 * 工具名写错则会被静默过滤掉。这里用断言把问题挡在构建期。</p>
 */
class BusinessQueryToolNamingTest {

    private static final String PREFIX = "query_";

    @Test
    void everyPresetQueryHasMatchingTool() {
        Set<String> queryIds = new QueryTemplateRegistry().all().stream()
                .map(QueryTemplate::id)
                .collect(Collectors.toSet());
        Set<String> toolQueryIds = declaredQueryToolIds();

        assertEquals(queryIds, toolQueryIds,
                "YAML 查询与 @Tool 方法必须一一对应，差异项如上");
    }

    @Test
    void allQueryToolsUseQueryPrefix() {
        Set<String> names = declaredToolNames();
        assertFalse(names.isEmpty(), "未发现任何 @Tool 方法");
        assertTrue(names.stream().allMatch(name -> name.startsWith(PREFIX)),
                "业务查询工具必须统一以 " + PREFIX + " 开头，否则角色过滤会失效");
    }

    @Test
    void merchantRoleSeesOnlyPermittedQueries() {
        QueryTemplateRegistry registry = new QueryTemplateRegistry();
        Set<String> allowed = registry.allowedQueryIds(RoleConstants.MERCHANT_USER);

        assertTrue(allowed.contains("sales_orders"), "商户应能查自己的订单");
        assertTrue(allowed.contains("product_catalog"), "商户应能查商品目录");
        assertFalse(allowed.contains("contract_list"), "商户不应看到合同列表");
        assertFalse(allowed.contains("purchase_orders"), "商户不应看到采购单");
    }

    @Test
    void salesRoleSeesOnlyOwnSalesQueries() {
        QueryTemplateRegistry registry = new QueryTemplateRegistry();
        Set<String> allowed = registry.allowedQueryIds(RoleConstants.SALES);

        // 销售看自己负责的销售数据、库存只读和商品目录，看不到采购单与分析工具
        assertTrue(allowed.contains("sales_orders"));
        assertTrue(allowed.contains("contract_list"));
        assertTrue(allowed.contains("inventory_snapshot"));
        assertFalse(allowed.contains("purchase_orders"), "销售不应看到采购单");
        assertFalse(allowed.contains("low_stock_alerts"), "预警清单只对管理员与采购开放");
    }

    @Test
    void purchaseRoleHasNoSalesOrderAccess() {
        QueryTemplateRegistry registry = new QueryTemplateRegistry();
        Set<String> allowed = registry.allowedQueryIds(RoleConstants.PURCHASE_ADMIN);

        // 备货看需求应走聚合，不应逐单查看客户与金额
        assertFalse(allowed.contains("sales_orders"), "采购不应看到销售订单列表");
        assertFalse(allowed.contains("sales_order_detail"), "采购不应看到销售订单明细");
        assertFalse(allowed.contains("sales_summary"), "采购不应看到按商户拆分的销售额");
        assertTrue(allowed.contains("purchase_orders"));
    }

    private static Set<String> declaredToolNames() {
        return Arrays.stream(BusinessQueryTool.class.getDeclaredMethods())
                .map(method -> method.getAnnotation(Tool.class))
                .filter(Objects::nonNull)
                .map(Tool::name)
                .collect(Collectors.toSet());
    }

    private static Set<String> declaredQueryToolIds() {
        return declaredToolNames().stream()
                .filter(name -> name.startsWith(PREFIX))
                .map(name -> name.substring(PREFIX.length()))
                .collect(Collectors.toSet());
    }
}
