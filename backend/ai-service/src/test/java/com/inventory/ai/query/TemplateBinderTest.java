package com.inventory.ai.query;

import com.inventory.common.RoleConstants;
import com.inventory.common.UserContext;
import com.inventory.common.exception.BusinessException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 预设查询参数绑定测试。
 *
 * <p>重点覆盖参数级角色权限：{@code merchantId} 只对销售与管理员开放，
 * 商户角色由服务端上下文强制注入，显式传入必须被拒绝。</p>
 */
class TemplateBinderTest {

    private static final long MERCHANT_A = 100L;
    private static final long SALES_USER = 77L;

    @AfterEach
    void clearContext() {
        UserContext.clear();
    }

    @Test
    void shouldInjectOwnerFilterForSalesRole() {
        UserContext.setUserId(SALES_USER);
        QueryTemplate template = salesOrdersTemplate();

        TemplateBinder.BoundQuery bound = TemplateBinder.bind(template,
                Map.of("fromDate", "2026-01-01", "toDate", "2026-01-31"),
                RoleConstants.SALES, null);

        assertTrue(bound.sql().contains("AND responsible_id = " + SALES_USER),
                "销售只能查询自己负责的订单");
        assertTrue(!bound.sql().contains("merchant_id = " + MERCHANT_A),
                "销售不应被注入商户过滤");
    }

    @Test
    void shouldNotInjectOwnerFilterForAdmin() {
        QueryTemplate template = salesOrdersTemplate();

        TemplateBinder.BoundQuery bound = TemplateBinder.bind(template,
                Map.of("fromDate", "2026-01-01", "toDate", "2026-01-31"),
                RoleConstants.SYSTEM_ADMIN, null);

        assertEquals(-1, bound.sql().indexOf("responsible_id ="), "管理员应看到全量数据");
        assertTrue(!bound.sql().contains("/* OWNER_FILTER */"), "占位符必须被移除");
    }

    @Test
    void shouldRejectMerchantIdPassedByMerchantRole() {
        QueryTemplate template = salesOrdersTemplate();

        BusinessException error = assertThrows(BusinessException.class, () ->
                TemplateBinder.bind(template,
                        Map.of("fromDate", "2026-01-01", "toDate", "2026-01-31", "merchantId", 2L),
                        RoleConstants.MERCHANT_USER, MERCHANT_A));

        assertTrue(error.getMessage().contains("merchantId"), "错误信息应指明被拒绝的参数");
        assertTrue(error.getMessage().contains("当前角色不能使用参数"), "错误信息应说明原因");
    }

    @Test
    void shouldUseDefaultWhenMerchantRoleOmitsMerchantId() {
        QueryTemplate template = salesOrdersTemplate();

        TemplateBinder.BoundQuery bound = TemplateBinder.bind(template,
                Map.of("fromDate", "2026-01-01", "toDate", "2026-01-31"),
                RoleConstants.MERCHANT_USER, MERCHANT_A);

        // 商户未传时按默认值 0 绑定，SQL 里保留「不按参数筛选」
        assertTrue(bound.sql().contains("0 = 0"));
        // 并且强制注入自身商户过滤
        assertTrue(bound.sql().contains("AND merchant_id = " + MERCHANT_A));
    }

    @Test
    void shouldRejectMerchantIdPassedBySalesRole() {
        QueryTemplate template = salesOrdersTemplate();

        // 销售只能看自己负责的订单，指定商户等于越权查看他人客户
        BusinessException error = assertThrows(BusinessException.class, () ->
                TemplateBinder.bind(template,
                        Map.of("fromDate", "2026-01-01", "toDate", "2026-01-31", "merchantId", 2L),
                        RoleConstants.SALES, MERCHANT_A));

        assertTrue(error.getMessage().contains("merchantId"));
    }

    @Test
    void shouldInjectMerchantFilterOnlyForMerchantRole() {
        UserContext.setUserId(999L);
        QueryTemplate template = salesOrdersTemplate();

        TemplateBinder.BoundQuery bound = TemplateBinder.bind(template,
                Map.of("fromDate", "2026-01-01", "toDate", "2026-01-31"),
                RoleConstants.MERCHANT_USER, MERCHANT_A);

        assertTrue(bound.sql().contains("AND merchant_id = " + MERCHANT_A));
        assertEquals(-1, bound.sql().indexOf("responsible_id ="),
                "商户的可见范围由商户过滤决定，不叠加负责人过滤");
    }

    @Test
    void shouldAllowParamsWithoutRoleDeclarationForAllRoles() {
        QueryTemplate template = salesOrdersTemplate();

        // limit 未声明 roles，商户可用
        TemplateBinder.BoundQuery bound = TemplateBinder.bind(template,
                Map.of("fromDate", "2026-01-01", "toDate", "2026-01-31", "limit", 10),
                RoleConstants.MERCHANT_USER, MERCHANT_A);

        assertTrue(bound.sql().contains("LIMIT 10"));
    }

    private static QueryTemplate salesOrdersTemplate() {
        Map<String, ParamSpec> params = new LinkedHashMap<>();
        params.put("fromDate", new ParamSpec("fromDate", ParamSpec.ParamType.DATE,
                null, true, null, null, null, null));
        params.put("toDate", new ParamSpec("toDate", ParamSpec.ParamType.DATE,
                null, true, null, null, null, null));
        params.put("merchantId", new ParamSpec("merchantId", ParamSpec.ParamType.LONG,
                null, false, 0L, null, null,
                Set.of("SYSTEM_ADMIN")));
        params.put("limit", new ParamSpec("limit", ParamSpec.ParamType.INT,
                null, false, 50, 200, null, null));

        return new QueryTemplate(
                "sales_orders",
                "sales",
                "销售订单列表",
                "sales_db",
                Set.of(RoleConstants.SYSTEM_ADMIN, RoleConstants.PURCHASE_ADMIN,
                        RoleConstants.SALES, RoleConstants.MERCHANT_USER),
                true,
                "responsible_id",
                List.of(),
                params,
                """
                        SELECT so.order_no
                        FROM sales_order so
                        WHERE so.is_deleted = 0
                          AND so.create_time >= :fromDate
                          AND (:merchantId = 0 OR so.merchant_id = :merchantId)
                          /* MERCHANT_FILTER */
                          /* OWNER_FILTER */
                        LIMIT :limit
                        """);
    }
}
