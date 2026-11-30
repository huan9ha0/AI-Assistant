package com.inventory.ai.query;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 自定义 SQL 的护栏阈值。
 */
@Data
@Component
@ConfigurationProperties(prefix = "ai.query-guard")
public class SqlGuardProperties {

    /** 模型未写 LIMIT 时追加的默认行数。 */
    private int defaultLimit = 100;

    /** EXPLAIN 预估扫描行数上限：纯明细查询，返回行数约等于扫描行数。 */
    private long maxScanRows = 50_000;

    /**
     * EXPLAIN 预估扫描行数上限：含 GROUP BY 或聚合函数的查询。
     *
     * <p>聚合结果的规模由分组数决定，与扫描行数无关；「本月总额」必然扫全表却只返回一行，
     * 用明细阈值会误杀。</p>
     */
    private long maxAggregateScanRows = 1_000_000;
}
