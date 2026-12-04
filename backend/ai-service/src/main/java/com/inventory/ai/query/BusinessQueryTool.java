package com.inventory.ai.query;

import com.inventory.common.UserContext;
import com.inventory.common.exception.BusinessException;
import com.inventory.common.exception.ErrorCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 业务数据查询工具集。
 *
 * <p>每个预设查询对应一个独立工具，参数由方法签名声明，模型无需再拼 JSON 字符串。
 * SQL 全部来自 {@code resources/queries/*.yml}，启动时校验表名、参数与 LIMIT。</p>
 *
 * <p>工具名统一为 {@code query_<queryId>}：注册阶段按当前角色的 YAML
 * {@code roles} 过滤，模型看不到无权调用的工具。</p>
 */
@Slf4j
@Component
public class BusinessQueryTool {

    /** 单次返回的最大字符数，超出截断并提示模型缩小范围。 */
    private static final int MAX_RESULT_CHARS = 5000;

    private final QueryTemplateRegistry registry;
    private final McpSqlExecutor executor;
    private final EnrichmentService enrichmentService;

    public BusinessQueryTool(
            QueryTemplateRegistry registry,
            McpSqlExecutor executor,
            EnrichmentService enrichmentService
    ) {
        this.registry = registry;
        this.executor = executor;
        this.enrichmentService = enrichmentService;
    }

    // ---------------------------------------------------------------- 销售

    @Tool(name = "query_sales_summary", description = """
            销售汇总：按时间/客户/状态聚合金额、件数、订单数。用于回答"卖了多少""哪个月最高"。
            聚合在数据库内完成并直接返回数字，不要自己累加明细。
            结果已按当前身份的数据范围过滤：管理员为全量，销售为自己负责的订单，商户为自己商户的采购额。
            所以商户视角下这就是"我在你们这买了多少"，不要说成平台销售额。
            只要订单明细 → query_sales_orders；查单笔订单 → query_sales_order_detail。
            """)
    public String salesSummary(
            @ToolParam(description = "起始日期，格式 yyyy-MM-dd") String fromDate,
            @ToolParam(description = "结束日期，格式 yyyy-MM-dd") String toDate,
            @ToolParam(description = "聚合粒度：day / week / month，默认 day", required = false)
            String granularity,
            @ToolParam(description = "分组维度：none / merchant / status，默认 none", required = false)
            String dimension,
            @ToolParam(description = "返回行数上限，默认 100，最大 200", required = false) Integer limit
    ) {
        return execute("sales_summary", args(
                "fromDate", fromDate, "toDate", toDate,
                "granularity", granularity, "dimension", dimension, "limit", limit));
    }

    @Tool(name = "query_sales_orders", description = """
            销售订单列表：按日期/状态/单号/客户过滤，返回单据头（订单号、金额、状态、下单时间）。
            用于"最近有哪些订单""这个客户下了几单"。
            结果已按当前身份过滤：销售只看到自己负责的订单，商户只看到自己商户的订单。
            因此"没有查到"通常意味着不在你的可见范围内，不要说成系统里不存在。
            要看订单里的商品明细 → query_sales_order_detail；要汇总金额 → query_sales_summary。
            """)
    public String salesOrders(
            @ToolParam(description = "起始日期，格式 yyyy-MM-dd") String fromDate,
            @ToolParam(description = "结束日期，格式 yyyy-MM-dd") String toDate,
            @ToolParam(description = "订单状态，必须传英文枚举值，留空表示不限。可选：QUOTATION_REQUEST（报价请求）、PENDING_ACCEPT（待客户接受）、INVENTORY_PENDING（库存处理中）、ACCEPTED（已接受）、PENDING_SIGN（待签字）、PREPARING（备货中）、SHIPPED（已发货）、SIGNED（已签收）、COMPLETED（已完成）、CANCELLED（已取消）", required = false) String status,
            @ToolParam(description = "订单号关键字，模糊匹配", required = false) String keyword,
            @ToolParam(description = "指定商户 ID，仅管理员可用；销售与商户的范围由系统强制注入",
                    required = false) Long merchantId,
            @ToolParam(description = "返回行数上限，默认 50，最大 200", required = false) Integer limit,
            @ToolParam(description = "分页偏移，默认 0", required = false) Integer offset
    ) {
        return execute("sales_orders", args(
                "fromDate", fromDate, "toDate", toDate, "status", status,
                "keyword", keyword, "merchantId", merchantId, "limit", limit, "offset", offset));
    }

    @Tool(name = "query_sales_order_detail", description = """
            单笔销售订单明细：按订单号精确查询，返回订单下每个 SKU 的数量、单价、小计与订单状态。
            用于"这单买了什么""订单走到哪一步了"。结果同样受当前身份的数据范围限制。
            不知道订单号时先用 query_sales_orders 查出来。
            """)
    public String salesOrderDetail(
            @ToolParam(description = "销售订单号，例如 SO-20261124-021") String orderNo
    ) {
        return execute("sales_order_detail", args("orderNo", orderNo));
    }

    @Tool(name = "query_contract_list", description = """
            合同列表：查看合同状态、金额、有效期，按到期日升序。
            用于"哪些合同快到期""某客户合同情况"。销售只看到自己创建的合同。
            不涉及合同的订单问题 → query_sales_orders。
            """)
    public String contractList(
            @ToolParam(description = "合同状态，必须传英文枚举值，留空表示不限。可选：DRAFT（草稿）、PENDING_CONFIRMATION（待客户确认）、EFFECTIVE（生效中）、REJECTED（已拒绝）、EXPIRED（已过期）、TERMINATED（已终止）", required = false) String status,
            @ToolParam(description = "返回行数上限，默认 50，最大 200", required = false) Integer limit
    ) {
        return execute("contract_list", args("status", status, "limit", limit));
    }

    // ---------------------------------------------------------------- 库存

    @Tool(name = "query_inventory_snapshot", description = """
            当前库存快照：按 SKU/仓库查各批次的数量、锁定量、可用量。
            用于"这个商品还有多少货""某个仓库有多少"。
            要看缺货清单 → query_low_stock_alerts；要看临期 → query_expiry_alerts。
            """)
    public String inventorySnapshot(
            @ToolParam(description = "SKU ID，0 或不传表示不限", required = false) Long skuId,
            @ToolParam(description = "仓库 ID，0 或不传表示不限", required = false) Long warehouseId,
            @ToolParam(description = "是否只看可用量大于 0 的批次，默认 false", required = false)
            Boolean onlyAvailable,
            @ToolParam(description = "返回行数上限，默认 50，最大 200", required = false) Integer limit
    ) {
        return execute("inventory_snapshot", args(
                "skuId", skuId, "warehouseId", warehouseId,
                "onlyAvailable", onlyAvailable, "limit", limit));
    }

    @Tool(name = "query_low_stock_alerts", description = """
            低库存预警：可用量低于预警线的仓库-SKU 清单，含预警下限与缺口数量。
            用于"哪些货不够了""要补什么"。
            已无库存但目前不缺货的看 query_inventory_snapshot。
            """)
    public String lowStockAlerts(
            @ToolParam(description = "返回行数上限，默认 50，最大 200", required = false) Integer limit
    ) {
        return execute("low_stock_alerts", args("limit", limit));
    }

    @Tool(name = "query_expiry_alerts", description = """
            临期批次预警：未来 N 天内到期的批次清单，返回剩余天数与数量。
            用于"哪些货快过期了"。默认 30 天。
            不动销的库存 → query_slow_moving。
            """)
    public String expiryAlerts(
            @ToolParam(description = "查询未来多少天内到期，默认 30，最大 365", required = false)
            Integer days,
            @ToolParam(description = "返回行数上限，默认 50，最大 200", required = false) Integer limit
    ) {
        return execute("expiry_alerts", args("days", days, "limit", limit));
    }

    @Tool(name = "query_slow_moving", description = """
            呆滞库存：有库存但近 N 天没有销售出库的仓库-SKU。默认 90 天。
            用于"哪些货压在仓里卖不动"。
            临期问题 → query_expiry_alerts。
            """)
    public String slowMoving(
            @ToolParam(description = "统计未来多少天无出库，默认 90，最大 365", required = false)
            Integer days,
            @ToolParam(description = "返回行数上限，默认 50，最大 200", required = false) Integer limit
    ) {
        return execute("slow_moving", args("days", days, "limit", limit));
    }

    // ---------------------------------------------------------------- 采购

    @Tool(name = "query_purchase_summary", description = """
            采购汇总：按时间/状态聚合采购单数与金额。回答"这个月采购了多少钱"。
            聚合在数据库内完成，不要自己累加。
            要具体单据 → query_purchase_orders。
            """)
    public String purchaseSummary(
            @ToolParam(description = "起始日期，格式 yyyy-MM-dd") String fromDate,
            @ToolParam(description = "结束日期，格式 yyyy-MM-dd") String toDate,
            @ToolParam(description = "聚合粒度：day / week / month，默认 month", required = false)
            String granularity,
            @ToolParam(description = "采购单状态，必须传英文枚举值，留空表示不限。可选：WAITING（待入库）、PARTIAL（部分入库）、COMPLETED（已完成）、CANCELLED（已取消）", required = false) String status,
            @ToolParam(description = "返回行数上限，默认 100，最大 200", required = false) Integer limit
    ) {
        return execute("purchase_summary", args(
                "fromDate", fromDate, "toDate", toDate,
                "granularity", granularity, "status", status, "limit", limit));
    }

    @Tool(name = "query_purchase_orders", description = """
            采购订单列表：按状态/单号/供应商过滤，返回单据头信息。
            用于"最近采购了哪些单""这家供应商的单子"。
            要看单里的商品 → query_purchase_order_detail；要看还没到货的 → query_purchase_in_transit。
            """)
    public String purchaseOrders(
            @ToolParam(description = "采购单状态，必须传英文枚举值，留空表示不限。可选：WAITING（待入库）、PARTIAL（部分入库）、COMPLETED（已完成）、CANCELLED（已取消）", required = false) String status,
            @ToolParam(description = "单号或供应商关键字，模糊匹配", required = false) String keyword,
            @ToolParam(description = "返回行数上限，默认 50，最大 200", required = false) Integer limit,
            @ToolParam(description = "分页偏移，默认 0", required = false) Integer offset
    ) {
        return execute("purchase_orders", args(
                "status", status, "keyword", keyword, "limit", limit, "offset", offset));
    }

    @Tool(name = "query_purchase_in_transit", description = """
            在途采购：只统计 WAITING / PARTIAL 状态、仍有待入库数量的明细。
            用于"还有多少货在路上""预计什么时候到"。
            已入库的采购 → query_purchase_orders。
            """)
    public String purchaseInTransit(
            @ToolParam(description = "SKU ID，0 或不传表示不限", required = false) Long skuId,
            @ToolParam(description = "返回行数上限，默认 50，最大 200", required = false) Integer limit
    ) {
        return execute("purchase_in_transit", args("skuId", skuId, "limit", limit));
    }

    @Tool(name = "query_purchase_order_detail", description = """
            单笔采购订单明细：按订单号精确查询，返回每个 SKU 的订购、已收、待收数量与单价。
            不知道订单号时先用 query_purchase_orders 查。
            """)
    public String purchaseOrderDetail(
            @ToolParam(description = "采购订单号，例如 PO-20261124-001") String orderNo
    ) {
        return execute("purchase_order_detail", args("orderNo", orderNo));
    }

    // ---------------------------------------------------------------- 商品

    @Tool(name = "query_product_catalog", description = """
            商品与 SKU 价格目录：按关键词查商品名称、SKU 规格、销售单价。
            用于"有什么商品""这个商品多少钱"。
            要查库存数量 → query_inventory_snapshot。
            """)
    public String productCatalog(
            @ToolParam(description = "商品名称或 SKU 关键字，模糊匹配", required = false) String keyword,
            @ToolParam(description = "返回行数上限，默认 50，最大 200", required = false) Integer limit
    ) {
        return execute("product_catalog", args("keyword", keyword, "limit", limit));
    }

    // ---------------------------------------------------------------- 内部

    /**
     * 执行预设查询：校验角色 → 绑定参数 → 经 MCP 查询 → 补全展示字段 → 渲染表格。
     */
    private String execute(String queryId, Map<String, Object> args) {
        Long roleId = UserContext.getRoleId();
        log.debug("业务查询请求：queryId={}, args={}, role={}", queryId, args, roleId);
        try {
            QueryTemplate template = registry.find(queryId)
                    .orElseThrow(() -> new BusinessException(ErrorCode.PARAM_ERROR.getCode(),
                            "未知查询类型：" + queryId));
            if (!template.allows(roleId)) {
                throw new BusinessException(ErrorCode.FORBIDDEN.getCode(),
                        "当前角色无权使用查询：" + queryId);
            }
            TemplateBinder.BoundQuery bound =
                    TemplateBinder.bind(template, args, roleId, UserContext.getMerchantId());
            List<Map<String, Object>> rows = executor.query(template.source(), bound.sql());
            rows = enrichmentService.enrich(rows, template.enrichments());
            return render(template, rows);
        } catch (BusinessException exception) {
            log.info("业务查询失败：queryId={}, args={}, reason={}",
                    queryId, args, exception.getMessage());
            throw exception;
        }
    }

    /** 组装参数表，忽略未赋值项，避免把 null 传给绑定器。 */
    private static Map<String, Object> args(Object... pairs) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            if (pairs[i + 1] != null) {
                result.put((String) pairs[i], pairs[i + 1]);
            }
        }
        return result;
    }

    /** 渲染为紧凑表格，控制 token 消耗；超长时截断并提示。 */
    private String render(QueryTemplate template, List<Map<String, Object>> rows) {
        StringBuilder out = new StringBuilder(256);
        if (rows.isEmpty()) {
            return "查询 " + template.id() + " 未返回数据（条件范围内没有匹配记录）。";
        }

        List<String> columns = List.copyOf(rows.get(0).keySet());
        out.append("查询 ").append(template.id())
                .append(" 返回 ").append(rows.size()).append(" 行\n");
        out.append(String.join(" | ", columns)).append('\n');

        int emitted = 0;
        for (Map<String, Object> row : rows) {
            StringBuilder line = new StringBuilder();
            for (String column : columns) {
                if (line.length() > 0) {
                    line.append(" | ");
                }
                Object value = row.get(column);
                line.append(value == null ? "" : String.valueOf(value));
            }
            if (out.length() + line.length() > MAX_RESULT_CHARS) {
                out.append("...（结果过长已截断，共 ").append(rows.size())
                        .append(" 行，已返回 ").append(emitted)
                        .append(" 行；请缩小查询范围或降低 limit）\n");
                return out.toString();
            }
            out.append(line).append('\n');
            emitted++;
        }
        return out.toString();
    }
}
