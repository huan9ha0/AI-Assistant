package com.inventory.ai.query;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 补全跨库展示字段。
 *
 * <p>DBHub 按库隔离，无法跨库 JOIN。查询只返回业务 id，由本服务按 id 批量取名称，
 * 避免逐行查询造成 N+1。</p>
 */
@Slf4j
@Component
public class EnrichmentService {

    private static final int MAX_IDS_PER_LOOKUP = 500;

    private final McpSqlExecutor executor;

    public EnrichmentService(McpSqlExecutor executor) {
        this.executor = executor;
    }

    /**
     * 按模板声明的补全项，为结果行补充可读名称。
     */
    public List<Map<String, Object>> enrich(List<Map<String, Object>> rows,
                                            List<QueryTemplate.Enrichment> enrichments) {
        if (rows == null || rows.isEmpty() || enrichments == null || enrichments.isEmpty()) {
            return rows == null ? List.of() : rows;
        }
        List<Map<String, Object>> enriched = new ArrayList<>(rows.size());
        for (Map<String, Object> row : rows) {
            enriched.add(new LinkedHashMap<>(row));
        }

        for (QueryTemplate.Enrichment enrichment : enrichments) {
            switch (enrichment) {
                case SKU_INFO -> attach(enriched, "sku_id",
                        "SELECT id, sku_code, sku_name FROM product_sku WHERE id IN (%s)",
                        "catalog_db", Map.of("sku_code", "sku_code", "sku_name", "sku_name"));
                case WAREHOUSE_INFO -> attach(enriched, "warehouse_id",
                        "SELECT id, warehouse_name FROM warehouse WHERE id IN (%s)",
                        "inventory_db", Map.of("warehouse_name", "warehouse_name"));
                case MERCHANT_INFO -> attach(enriched, "merchant_id",
                        "SELECT id, merchant_name FROM merchant WHERE id IN (%s)",
                        "identity_db", Map.of("merchant_name", "merchant_name"));
                default -> { }
            }
        }
        return enriched;
    }

    /**
     * 收集某一列的 id，批量查询后把结果列写入每一行。
     *
     * @param sqlTemplate     含 %s 占位、用于拼接 IN 列表的只读 SQL
     * @param extraColumns    查询结果列 → 输出列名
     */
    private void attach(List<Map<String, Object>> rows,
                        String keyColumn,
                        String sqlTemplate,
                        String source,
                        Map<String, String> extraColumns) {
        Set<Long> ids = new LinkedHashSet<>();
        for (Map<String, Object> row : rows) {
            Long id = toLong(row.get(keyColumn));
            if (id != null) {
                ids.add(id);
            }
        }
        if (ids.isEmpty()) {
            return;
        }
        if (ids.size() > MAX_IDS_PER_LOOKUP) {
            log.warn("补全 id 数量过多，仅处理前 {} 个", MAX_IDS_PER_LOOKUP);
            ids = ids.stream().limit(MAX_IDS_PER_LOOKUP).collect(LinkedHashSet::new, Set::add, Set::addAll);
        }

        String inList = String.join(",", ids.stream().map(String::valueOf).toList());
        List<Map<String, Object>> dictRows;
        try {
            dictRows = executor.query(source, sqlTemplate.formatted(inList));
        } catch (RuntimeException exception) {
            // 补全失败不应让主查询失败，降级为只有 id
            log.warn("补全 {} 失败，返回原始 id", keyColumn, exception);
            return;
        }

        Map<Long, Map<String, Object>> dictionary = new HashMap<>();
        for (Map<String, Object> dictRow : dictRows) {
            Long id = toLong(dictRow.get("id"));
            if (id != null) {
                dictionary.put(id, dictRow);
            }
        }

        for (Map<String, Object> row : rows) {
            Long id = toLong(row.get(keyColumn));
            Map<String, Object> found = id == null ? null : dictionary.get(id);
            if (found == null) {
                continue;
            }
            extraColumns.forEach((sourceColumn, targetColumn) -> {
                Object value = found.get(sourceColumn);
                if (value != null) {
                    row.put(targetColumn, value);
                }
            });
        }
    }

    private Long toLong(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return Long.parseLong(String.valueOf(value).trim());
        } catch (NumberFormatException exception) {
            return null;
        }
    }
}
