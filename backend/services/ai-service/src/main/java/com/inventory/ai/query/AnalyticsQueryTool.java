package com.inventory.ai.query;

import com.inventory.common.RoleConstants;
import com.inventory.common.UserContext;
import com.inventory.common.exception.BusinessException;
import com.inventory.common.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 自定义分析查询工具。
 *
 * <p>用于预设查询覆盖不了的灵活场景。模型自己写只读 SQL，服务端通过 {@link SqlGuard}
 * 执行语句类型、表白名单、敏感字段、LIMIT 与 EXPLAIN 预检五道校验。</p>
 *
 * <p>本工具不做结果离载：超出上限直接截断并告知模型，由模型决定聚合重算、
 * 缩小范围还是提示用户到业务页面分页查看。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AnalyticsQueryTool {

    /** 单次返回给模型的字符上限。 */
    private static final int MAX_RESULT_CHARS = 6000;

    private final SqlGuard sqlGuard;
    private final McpSqlExecutor executor;
    private final EnrichmentService enrichmentService;

    @Tool(
            name = "query_analytics",
            description = """
                    自定义只读 SQL 查询。预设查询（query_*）覆盖不了时使用。

                    中等复杂度的单次取数可以直接用，不必先加载 skill；
                    需要完整分析方法论（口径定义、探索路径、异常归因）时再 load_skill(data-analysis)。

                    参数：source 数据源，sql 单条 SELECT 语句。

                    可用表与关键字段：
                    sales_db
                      sales_order        order_no, merchant_id, total_amount, order_status, create_time
                      sales_order_item   sales_order_id, sku_id, quantity, unit_price, subtotal
                      contract           合同
                    purchase_db
                      purchase_order     order_no, supplier_id, total_amount, order_status, delivery_date
                      purchase_order_item / supplier / purchase_settlement / purchase_payment_record
                    inventory_db
                      warehouse_inventory  warehouse_id, sku_id, batch_id, quantity, locked_quantity,
                                           available_quantity, min_quantity, max_quantity
                      inventory_batch      sku_id, batch_no, expiry_date, purchase_unit_price
                      inventory_log / transfer_order / receipt_note(_item) /
                      outbound_note(_item) / inventory_count(_item) / warehouse
                    catalog_db         product / product_sku(sku_code, sku_name, spec, purchase_price, sales_price)
                    identity_db        merchant(merchant_name, region, cooperation_level, receivable_balance)

                    约定：
                    - 业务主表都有 is_deleted，统计时加 is_deleted = 0；流水与明细表无此字段
                    - 金额单位为元；sales_order.total_amount 是订单含税总额
                    - order_status 取值随单据类型不同，不确定时先 SELECT DISTINCT order_status 再筛选

                    服务端强制校验：
                    - 只允许单条 SELECT；表必须在白名单；禁止 password、bank_account 等敏感字段
                    - 没写 LIMIT 自动补 100，上限 1000
                    - 执行前 EXPLAIN 预检：纯明细查询超过 5 万行拒绝，含 GROUP BY 或聚合函数的放宽到 100 万行

                    写法：
                    - 统计类问题（多少/平均/占比/趋势）一律 GROUP BY 在库内算完，不要拉明细自己累加
                    - 需要总数时单独 SELECT COUNT(*)，不要靠翻页累加
                    - 跨库不能 JOIN：分别查询后按 sku_id / merchant_id 等业务键在回答里关联
                    - 表名或列名不确定时先写最小查询验证，报错会返回可用表清单或数据库错误
                    """)
    public String query(
            @ToolParam(description = "数据源：sales_db / inventory_db / purchase_db / catalog_db") String source,
            @ToolParam(description = "单条只读 SELECT 语句") String sql
    ) {
        Long roleId = UserContext.getRoleId();
        if (roleId == null || roleId != RoleConstants.SYSTEM_ADMIN) {
            throw new BusinessException(ErrorCode.FORBIDDEN.getCode(),
                    "自定义分析查询仅对系统管理员开放，请改用预设查询工具");
        }

        String normalizedSource = source == null ? "" : source.trim().toLowerCase();
        SqlGuard.GuardedQuery guarded;
        try {
            guarded = sqlGuard.check(normalizedSource, sql);
        } catch (IllegalArgumentException exception) {
            log.info("query_analytics 被守卫拒绝：source={}, reason={}", normalizedSource, exception.getMessage());
            throw new BusinessException(ErrorCode.PARAM_ERROR.getCode(), exception.getMessage());
        }

        log.info("query_analytics 执行：source={}, estimatedRows={}, limitAppended={}",
                normalizedSource, guarded.estimatedRows(), guarded.limitAppended());

        List<Map<String, Object>> rows = executor.query(normalizedSource, guarded.sql());
        rows = enrichmentService.enrich(rows, enrichmentsFor(rows));
        return render(guarded, rows);
    }

    /**
     * 结果里出现业务 id 时自动补全名称，避免模型自己再查一轮。
     */
    private List<QueryTemplate.Enrichment> enrichmentsFor(List<Map<String, Object>> rows) {
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<String, Object> first = rows.get(0);
        List<QueryTemplate.Enrichment> enrichments = new java.util.ArrayList<>();
        if (first.containsKey("sku_id")) {
            enrichments.add(QueryTemplate.Enrichment.SKU_INFO);
        }
        if (first.containsKey("warehouse_id")) {
            enrichments.add(QueryTemplate.Enrichment.WAREHOUSE_INFO);
        }
        if (first.containsKey("merchant_id")) {
            enrichments.add(QueryTemplate.Enrichment.MERCHANT_INFO);
        }
        return enrichments;
    }

    /** 渲染为紧凑表格，超长截断并明确告知模型"这不是全部"。 */
    private String render(SqlGuard.GuardedQuery guarded, List<Map<String, Object>> rows) {
        StringBuilder out = new StringBuilder(256);
        if (rows.isEmpty()) {
            return "查询未返回数据。若预期有数据，请检查过滤条件是否正确。";
        }

        List<String> columns = List.copyOf(rows.get(0).keySet());
        out.append("返回 ").append(rows.size()).append(" 行")
                .append("（预估扫描 ").append(guarded.estimatedRows()).append(" 行")
                .append(guarded.limitAppended() ? "，已自动追加 LIMIT" : "")
                .append("）\n");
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
                out.append("...（输出过长已截断，共 ").append(rows.size())
                        .append(" 行，已显示 ").append(emitted).append(" 行）\n");
                return out.toString();
            }
            out.append(line).append('\n');
            emitted++;
        }

        if (guarded.limitAppended()) {
            out.append("\n提示：结果受 LIMIT 限制，不代表全量。需要总量请用聚合函数（COUNT/SUM）单独查询。\n");
        }
        return out.toString();
    }
}
