package com.inventory.ai.query;

import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;
import com.inventory.common.RoleConstants;
import net.sf.jsqlparser.parser.CCJSqlParserUtil;
import net.sf.jsqlparser.statement.Statement;
import net.sf.jsqlparser.statement.select.Select;
import net.sf.jsqlparser.util.TablesNamesFinder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 预设查询注册表。
 *
 * <p>启动阶段加载 classpath:queries/*.yml 并完成全部校验：语句必须是单条 SELECT、
 * 表名必须在所属数据源白名单内、命名参数必须全部声明、必须带 LIMIT。
 * 任一模板不合规都会让应用启动失败，避免问题留到线上。</p>
 */
@Component
public class QueryTemplateRegistry {

    private static final Logger log = LoggerFactory.getLogger(QueryTemplateRegistry.class);
    private static final Pattern NAMED_PARAM = Pattern.compile(":([A-Za-z][A-Za-z0-9_]*)");
    private static final String MERCHANT_FILTER_MARK = "/* MERCHANT_FILTER */";
    private static final String OWNER_FILTER_MARK = "/* OWNER_FILTER */";
    private static final Pattern LIMIT_PATTERN = Pattern.compile("(?i)\\blimit\\b");

    /** 每个数据源允许访问的表，与只读账号的授权保持一致。 */
    private static final Map<String, Set<String>> ALLOWED_TABLES = Map.of(
            "sales_db", Set.of("sales_order", "sales_order_item", "contract"),
            "purchase_db", Set.of("purchase_order", "purchase_order_item", "supplier"),
            "inventory_db", Set.of("warehouse", "warehouse_inventory", "inventory_batch",
                    "inventory_log", "transfer_order", "receipt_note", "receipt_note_item"),
            "catalog_db", Set.of("product", "product_sku")
    );

    private final Map<String, QueryTemplate> templates;

    public QueryTemplateRegistry() {
        this.templates = load(new PathMatchingResourcePatternResolver());
        log.info("预设查询模板已加载：{} 个", templates.size());
    }

    /** 按 id 查找模板。 */
    public Optional<QueryTemplate> find(String id) {
        return Optional.ofNullable(templates.get(id));
    }

    /** 全部模板，按业务域与 id 排序。 */
    public List<QueryTemplate> all() {
        return new ArrayList<>(templates.values());
    }

    /** 当前角色可用的模板。 */
    public List<QueryTemplate> available(Long roleId) {
        return templates.values().stream().filter(t -> t.allows(roleId)).toList();
    }

    /**
     * 当前角色可用的查询 id 集合。
     *
     * <p>供工具注册阶段过滤：没有权限的查询不会出现在模型的 tools 数组里，
     * 模型无从调用，也就不存在「先调用再被拒」的无效往返。</p>
     */
    public Set<String> allowedQueryIds(Long roleId) {
        return available(roleId).stream()
                .map(QueryTemplate::id)
                .collect(Collectors.toUnmodifiableSet());
    }

    /** 供错误信息使用的可用查询 id 列表。 */
    public String describeAvailableIds(Long roleId) {
        return available(roleId).stream().map(QueryTemplate::id).sorted().toList().toString();
    }

    // ---------------------------------------------------------------- 加载与校验

    private Map<String, QueryTemplate> load(PathMatchingResourcePatternResolver resolver) {
        // YAML 中的 type 使用小写（date/string/int），需开启枚举大小写不敏感
        YAMLMapper mapper = YAMLMapper.builder()
                .enable(MapperFeature.ACCEPT_CASE_INSENSITIVE_ENUMS)
                .build();
        Map<String, QueryTemplate> loaded = new LinkedHashMap<>();
        Resource[] resources;
        try {
            resources = resolver.getResources("classpath*:queries/*.yml");
        } catch (IOException exception) {
            throw new IllegalStateException("读取预设查询目录失败", exception);
        }
        for (Resource resource : resources) {
            try (InputStream input = resource.getInputStream()) {
                List<TemplateDto> dtos = mapper.readValue(input, new TypeReference<List<TemplateDto>>() { });
                for (TemplateDto dto : dtos) {
                    QueryTemplate template = validate(dto, resource.getFilename());
                    if (loaded.putIfAbsent(template.id(), template) != null) {
                        throw new IllegalStateException("预设查询 id 重复：" + template.id());
                    }
                }
            } catch (IOException exception) {
                throw new IllegalStateException("解析预设查询失败：" + resource, exception);
            }
        }
        return Collections.unmodifiableMap(loaded);
    }

    private QueryTemplate validate(TemplateDto dto, String fileName) {
        String where = fileName + "#" + dto.id();

        if (dto.id() == null || !dto.id().matches("[a-z][a-z0-9_]{1,63}")) {
            throw new IllegalStateException("预设查询 id 不合法：" + where);
        }
        if (dto.source() == null || !ALLOWED_TABLES.containsKey(dto.source())) {
            throw new IllegalStateException("预设查询数据源不合法：" + where);
        }
        if (dto.sql() == null || dto.sql().isBlank()) {
            throw new IllegalStateException("预设查询缺少 SQL：" + where);
        }

        Select select = parseSelect(dto.sql(), where);
        Set<String> tables = extractTables(select, where);
        Set<String> allowed = ALLOWED_TABLES.get(dto.source());
        Set<String> denied = new TreeSet<>(tables);
        denied.removeAll(allowed);
        if (!denied.isEmpty()) {
            throw new IllegalStateException("预设查询访问了未授权表 " + denied + "：" + where);
        }

        Map<String, ParamSpec> params = new LinkedHashMap<>();
        if (dto.params() != null) {
            for (ParamSpec spec : dto.params()) {
                if (spec.name() == null || !spec.name().matches("[A-Za-z][A-Za-z0-9_]{0,63}")) {
                    throw new IllegalStateException("参数名不合法：" + where);
                }
                if (params.putIfAbsent(spec.name(), spec) != null) {
                    throw new IllegalStateException("参数重复：" + spec.name() + " " + where);
                }
                if (spec.type() == ParamSpec.ParamType.ENUM && spec.values().isEmpty()) {
                    throw new IllegalStateException("枚举参数缺少可选值：" + spec.name() + " " + where);
                }
                for (String role : spec.roles()) {
                    if (!RoleNames.isKnown(role)) {
                        throw new IllegalStateException(
                                "参数 " + spec.name() + " 声明了未知角色：" + role + " " + where);
                    }
                }
            }
        }

        Matcher matcher = NAMED_PARAM.matcher(dto.sql());
        while (matcher.find()) {
            String name = matcher.group(1);
            if (!params.containsKey(name)) {
                throw new IllegalStateException("SQL 使用了未声明的参数 :" + name + "：" + where);
            }
        }
        params.forEach((name, spec) -> {
            if (!dto.sql().contains(":" + name)) {
                throw new IllegalStateException("参数 :" + name + " 未在 SQL 中使用：" + where);
            }
        });

        if (!LIMIT_PATTERN.matcher(dto.sql()).find()) {
            throw new IllegalStateException("预设查询必须带 LIMIT：" + where);
        }

        boolean merchantScoped = Boolean.TRUE.equals(dto.merchantScoped());
        if (merchantScoped && !dto.sql().contains(MERCHANT_FILTER_MARK)) {
            throw new IllegalStateException("商户级查询缺少 " + MERCHANT_FILTER_MARK + " 占位：" + where);
        }


        Set<Long> roles = new TreeSet<>();
        if (dto.roles() != null) {
            for (String role : dto.roles()) {
                Long roleId = RoleNames.idOf(role);
                if (roleId == null) {
                    throw new IllegalStateException("未知角色：" + role + " " + where);
                }
                roles.add(roleId);
            }
        }
        if (roles.isEmpty()) {
            throw new IllegalStateException("预设查询未声明可用角色：" + where);
        }

        String ownerColumn = dto.ownerColumn() == null ? "" : dto.ownerColumn().trim();
        if (!ownerColumn.isEmpty()) {
            if (!ownerColumn.matches("[A-Za-z][A-Za-z0-9_]{0,63}")) {
                throw new IllegalStateException("负责人列名不合法：" + ownerColumn + " " + where);
            }
            if (!dto.sql().contains(OWNER_FILTER_MARK)) {
                throw new IllegalStateException("负责人隔离查询缺少 " + OWNER_FILTER_MARK + " 占位：" + where);
            }
            if (!roles.contains(RoleNames.idOf("SALES"))) {
                throw new IllegalStateException("声明了负责人隔离但未授权销售角色：" + where);
            }
        }

        return new QueryTemplate(
                dto.id(),
                dto.category() == null ? "" : dto.category(),
                dto.description() == null ? "" : dto.description(),
                dto.source(),
                roles,
                merchantScoped,
                ownerColumn,
                dto.enrich(),
                params,
                dto.sql().trim()
        );
    }

    private Select parseSelect(String sql, String where) {
        Statement statement;
        try {
            statement = CCJSqlParserUtil.parse(sql);
        } catch (Exception exception) {
            throw new IllegalStateException("预设查询 SQL 无法解析：" + where, exception);
        }
        if (!(statement instanceof Select select)) {
            throw new IllegalStateException("预设查询必须是 SELECT：" + where);
        }
        return select;
    }

    private Set<String> extractTables(Select select, String where) {
        Set<String> tables = new TreeSet<>();
        try {
            for (String table : new TablesNamesFinder().getTableList(select)) {
                tables.add(table.toLowerCase(Locale.ROOT));
            }
        } catch (Exception exception) {
            throw new IllegalStateException("预设查询表名解析失败：" + where, exception);
        }
        return tables;
    }

    /** YAML 反序列化载体，随后转换为不可变模板。 */
    private record TemplateDto(
            String id,
            String category,
            String description,
            String source,
            List<String> roles,
            Boolean merchantScoped,
            String ownerColumn,
            List<QueryTemplate.Enrichment> enrich,
            List<ParamSpec> params,
            String sql
    ) { }
}
