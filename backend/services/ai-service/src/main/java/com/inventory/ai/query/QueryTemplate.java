package com.inventory.ai.query;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 一条预设查询模板。
 *
 * @param id            查询标识，模型通过它选择查询
 * @param category      业务域（销售/库存/采购/商品），仅用于展示分组
 * @param description   给模型看的用途说明
 * @param source        dbhub 数据源 id，例如 sales_db
 * @param roles         允许调用该查询的角色 ID
 * @param merchantScoped 是否按当前商户强制过滤（行级隔离，仅对商户角色生效）
 * @param ownerColumn   非空时，销售角色按该列等于当前用户过滤；为空表示不做负责人隔离
 * @param enrichments   需要应用层补全的展示字段
 * @param params        参数定义，按名称索引
 * @param sql           带命名参数的只读 SQL
 */
public record QueryTemplate(
        String id,
        String category,
        String description,
        String source,
        Set<Long> roles,
        boolean merchantScoped,
        String ownerColumn,
        List<Enrichment> enrichments,
        Map<String, ParamSpec> params,
        String sql
) {

    /** 需要应用层跨库补全的展示信息。 */
    public enum Enrichment {
        /** 按 sku_id 补全 SKU 编码与名称 */
        SKU_INFO,
        /** 按 warehouse_id 补全仓库名称 */
        WAREHOUSE_INFO,
        /** 按 merchant_id 补全商户名称 */
        MERCHANT_INFO
    }

    public QueryTemplate {
        roles = roles == null ? Set.of() : Set.copyOf(roles);
        ownerColumn = ownerColumn == null ? "" : ownerColumn.trim();
        enrichments = enrichments == null ? List.of() : List.copyOf(enrichments);
        params = params == null ? Map.of() : Map.copyOf(params);
    }

    /** 当前角色是否可以使用该查询。 */
    public boolean allows(Long roleId) {
        return roleId != null && roles.contains(roleId);
    }
}
