package com.inventory.ai.query;

import lombok.extern.slf4j.Slf4j;
import net.sf.jsqlparser.parser.CCJSqlParserUtil;
import net.sf.jsqlparser.statement.Statement;
import net.sf.jsqlparser.statement.select.Select;
import net.sf.jsqlparser.util.TablesNamesFinder;
import org.springframework.stereotype.Component;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 自定义 SQL 守卫。
 *
 * <p>模型可以写 SQL 做灵活分析，但语句必须经过五道关卡：
 * ① 只允许单条 SELECT/WITH；② 表必须在数据源白名单内；③ 禁止敏感字段；
 * ④ 强制追加 LIMIT；⑤ EXPLAIN 预估扫描行数，超阈值直接拒绝并反馈原因。</p>
 *
 * <p>这是应用层护栏，MCP 服务端的只读模式与只读账号权限仍是最终防线。</p>
 */
@Slf4j
@Component
public class SqlGuard {

    /** 每个数据源允许访问的表，与只读账号授权保持一致。 */
    /**
     * 各数据源允许查询的业务表。
     *
     * <p>只排除框架基础设施表（幂等、MQ 消息、文档请求等），业务表全部开放，
     * 否则管理员做分析时会频繁撞墙。敏感字段另有黑名单单独拦截。</p>
     */
    private static final Map<String, Set<String>> ALLOWED_TABLES = Map.of(
            "sales_db", Set.of("sales_order", "sales_order_item", "contract"),
            "purchase_db", Set.of("purchase_order", "purchase_order_item", "supplier",
                    "purchase_receipt_event", "purchase_settlement", "purchase_payment_record"),
            "inventory_db", Set.of("warehouse", "warehouse_inventory", "inventory_batch",
                    "inventory_log", "transfer_order", "receipt_note", "receipt_note_item",
                    "outbound_note", "outbound_note_item", "inventory_count", "inventory_count_item"),
            "catalog_db", Set.of("product", "product_sku"),
            "identity_db", Set.of("merchant")
    );

    /** 聚合查询特征：有 GROUP BY 或聚合函数时，扫描行数不再等于返回行数。 */
    private static final Pattern AGGREGATED = Pattern.compile(
            "(?i)\\b(group\\s+by|count\\s*\\(|sum\\s*\\(|avg\\s*\\(|min\\s*\\(|max\\s*\\()");

    /** 任何角色都不允许查询的字段。 */
    private static final Set<String> FORBIDDEN_COLUMNS = Set.of(
            "password", "token_version", "bank_account", "bank_name"
    );

    /** 高风险函数/语法：可被用于拖库、探测或无意义资源消耗。 */
    private static final List<String> FORBIDDEN_KEYWORDS = List.of(
            "sleep(", "benchmark(", "load_file(", "into outfile", "into dumpfile", "information_schema"
    );

    private static final Pattern LIMIT_PATTERN = Pattern.compile("(?i)\\blimit\\s+(\\d+)");
    private static final Pattern HAS_LIMIT = Pattern.compile("(?i)\\blimit\\b");
    private static final int HARD_MAX_ROWS = 1000;

    private final McpSqlExecutor executor;
    private final SqlGuardProperties properties;

    public SqlGuard(McpSqlExecutor executor, SqlGuardProperties properties) {
        this.executor = executor;
        this.properties = properties;
    }

    /** 校验结果：通过时返回可直接执行的 SQL 与预估扫描行数。 */
    public record GuardedQuery(String sql, long estimatedRows, boolean limitAppended) { }

    /**
     * 校验模型给出的 SQL。
     *
     * @throws IllegalArgumentException 任一关卡未通过，message 直接回传给模型用于自我纠正
     */
    public GuardedQuery check(String source, String sql) {
        if (sql == null || sql.isBlank()) {
            throw new IllegalArgumentException("SQL 不能为空");
        }
        String normalized = sql.trim();
        String lower = normalized.toLowerCase(Locale.ROOT);

        // ① 语句类型与多语句
        Statement statement = parse(normalized);
        if (!(statement instanceof Select)) {
            throw new IllegalArgumentException("只允许 SELECT 查询，当前语句不是查询");
        }
        if (countStatements(normalized) > 1) {
            throw new IllegalArgumentException("一次只能执行一条 SQL，请拆分成多次调用");
        }

        // ② 表白名单
        Set<String> allowed = ALLOWED_TABLES.getOrDefault(source, Set.of());
        Set<String> tables = extractTables(statement);
        if (tables.isEmpty()) {
            throw new IllegalArgumentException("未能识别查询涉及的表，请使用明确的表名");
        }
        Set<String> denied = new TreeSet<>(tables);
        denied.removeAll(allowed);
        if (!denied.isEmpty()) {
            throw new IllegalArgumentException(
                    "数据源 " + source + " 不允许查询这些表：" + denied + "。可用表：" + new TreeSet<>(allowed));
        }

        // ③ 敏感字段与危险语法
        for (String column : FORBIDDEN_COLUMNS) {
            if (Pattern.compile("(?<![a-z0-9_])" + column + "(?![a-z0-9_])").matcher(lower).find()) {
                throw new IllegalArgumentException("不允许查询敏感字段：" + column);
            }
        }
        for (String keyword : FORBIDDEN_KEYWORDS) {
            if (lower.contains(keyword)) {
                throw new IllegalArgumentException("SQL 包含不允许的语法：" + keyword.trim());
            }
        }

        // ④ 强制 LIMIT
        String guarded = normalized;
        boolean appended = false;
        if (!HAS_LIMIT.matcher(guarded).find()) {
            guarded = guarded.replaceAll(";\\s*$", "") + " LIMIT " + properties.getDefaultLimit();
            appended = true;
        } else {
            Matcher matcher = LIMIT_PATTERN.matcher(guarded);
            while (matcher.find()) {
                int value = Integer.parseInt(matcher.group(1));
                if (value > HARD_MAX_ROWS) {
                    throw new IllegalArgumentException("LIMIT 不能超过 " + HARD_MAX_ROWS + "，当前为 " + value);
                }
            }
        }

        // ⑤ EXPLAIN 预检：让数据库自己说出这条查询有多贵
        // 聚合查询的扫描行数不等于返回行数，「本月总额」必然扫全表但只返回一行，
        // 因此按查询形态使用不同阈值，避免误杀正常分析。
        long estimatedRows = estimateRows(source, guarded);
        boolean aggregated = AGGREGATED.matcher(guarded).find();
        long scanLimit = aggregated ? properties.getMaxAggregateScanRows() : properties.getMaxScanRows();
        if (estimatedRows > scanLimit) {
            throw new IllegalArgumentException(
                    "该查询预计扫描约 " + estimatedRows + " 行，超过上限 " + scanLimit
                            + "。请缩小范围：加时间条件、指定仓库/状态，或改用聚合查询（GROUP BY）");
        }
        return new GuardedQuery(guarded, estimatedRows, appended);
    }

    /** 解析失败直接拒绝，避免畸形 SQL 进入执行阶段。 */
    private Statement parse(String sql) {
        try {
            return CCJSqlParserUtil.parse(sql);
        } catch (Exception exception) {
            throw new IllegalArgumentException("SQL 语法错误：" + exception.getMessage());
        }
    }

    /** 粗略判断是否包含多条语句（分号在字符串内的情况在只读场景可忽略）。 */
    private int countStatements(String sql) {
        String stripped = sql.replaceAll(";\\s*$", "");
        return stripped.contains(";") ? 2 : 1;
    }

    @SuppressWarnings("unchecked")
    private Set<String> extractTables(Statement statement) {
        Set<String> tables = new LinkedHashSet<>();
        try {
            for (Object table : new TablesNamesFinder().getTableList(statement)) {
                tables.add(String.valueOf(table).toLowerCase(Locale.ROOT));
            }
        } catch (Exception exception) {
            throw new IllegalArgumentException("无法解析查询涉及的表：" + exception.getMessage());
        }
        return tables;
    }

    /**
     * 用 EXPLAIN 预估扫描行数。
     *
     * <p>取各表 rows 的最外层最大值；正常情况下多表 JOIN 的影响会体现为单表 rows 偏大。
     * EXPLAIN 自身失败时保守放行，由后续执行超时兜底。</p>
     */
    private long estimateRows(String source, String sql) {
        try {
            List<Map<String, Object>> plan = executor.query(source, "EXPLAIN " + sql);
            long max = 0;
            for (Map<String, Object> row : plan) {
                Object value = row.get("rows");
                if (value == null) {
                    continue;
                }
                try {
                    max = Math.max(max, Long.parseLong(String.valueOf(value).trim()));
                } catch (NumberFormatException ignored) {
                    // 非数字忽略
                }
            }
            return max;
        } catch (RuntimeException exception) {
            log.warn("EXPLAIN 预检失败，放行执行，source={}", source, exception);
            return 0;
        }
    }
}
