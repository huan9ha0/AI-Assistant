package com.inventory.ai.query;

import com.inventory.common.RoleConstants;
import com.inventory.common.UserContext;
import com.inventory.common.exception.BusinessException;
import com.inventory.common.exception.ErrorCode;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 把模型给出的参数绑定进预设 SQL。
 *
 * <p>安全策略：枚举只接受声明过的取值，数值与日期强类型解析后内联，字符串做字面量转义并限长。
 * 因此模型无法通过参数值改变 SQL 结构。</p>
 */
public final class TemplateBinder {

    /** 商户级查询在 SQL 中声明的过滤占位注释。 */
    private static final String MERCHANT_FILTER_MARK = "/* MERCHANT_FILTER */";
    /** 负责人隔离查询在 SQL 中声明的过滤占位注释。 */
    private static final String OWNER_FILTER_MARK = "/* OWNER_FILTER */";

    private TemplateBinder() {
    }

    /** 绑定结果：可直接交给 MCP 执行的 SQL。 */
    public record BoundQuery(String sql, Map<String, Object> effectiveArgs) { }

    /**
     * 校验并绑定参数。
     *
     * @param template 预设查询模板
     * @param rawArgs  模型传入的参数
     * @param roleId   当前角色
     * @param merchantId 当前商户（商户角色必填）
     */
    public static BoundQuery bind(QueryTemplate template,
                                  Map<String, Object> rawArgs,
                                  Long roleId,
                                  Long merchantId) {
        Map<String, Object> args = new LinkedHashMap<>();
        Map<String, Object> provided = rawArgs == null ? Map.of() : rawArgs;

        for (String key : provided.keySet()) {
            if (!template.params().containsKey(key)) {
                throw badRequest("查询 " + template.id() + " 不支持参数：" + key
                        + "，可用参数：" + template.params().keySet());
            }
        }

        for (ParamSpec spec : template.params().values()) {
            Object value = provided.get(spec.name());
            boolean hasValue = value != null
                    && !(value instanceof String text && text.isBlank());

            // 参数级角色权限：当前角色不可用时，显式传入直接拒绝，未传入按默认值填充占位符
            if (!spec.allows(roleId)) {
                if (hasValue) {
                    throw badRequest("当前角色不能使用参数：" + spec.name()
                            + "（查询 " + template.id() + "）");
                }
                args.put(spec.name(), coerce(spec, spec.effectiveValue(), template.id()));
                continue;
            }

            if (!hasValue) {
                if (spec.required()) {
                    throw badRequest("查询 " + template.id() + " 缺少必填参数：" + spec.name()
                            + "（" + describe(spec) + "）");
                }
                value = spec.effectiveValue();
            }
            args.put(spec.name(), coerce(spec, value, template.id()));
        }

        String sql = render(template.sql(), args);

        if (template.merchantScoped()) {
            sql = applyMerchantFilter(sql, roleId, merchantId, template.id());
        }
        if (!template.ownerColumn().isEmpty()) {
            sql = applyOwnerFilter(sql, template.ownerColumn(), roleId, template.id());
        }
        return new BoundQuery(sql, args);
    }

    /** 商户角色强制注入自身过滤，非商户角色移除占位。 */
    private static String applyMerchantFilter(String sql, Long roleId, Long merchantId, String queryId) {
        if (RoleConstants.MERCHANT_USER == (roleId == null ? -1L : roleId)) {
            if (merchantId == null) {
                throw new BusinessException(ErrorCode.FORBIDDEN.getCode(), "当前账号未绑定商户，无法查询该数据");
            }
            return sql.replace(MERCHANT_FILTER_MARK, "AND merchant_id = " + merchantId + " ");
        }
        return sql.replace(MERCHANT_FILTER_MARK, " ");
    }

    /**
     * 销售角色强制注入负责人过滤，其他角色移除占位。
     *
     * <p>商户的行级隔离由 {@link #applyMerchantFilter} 负责；两者可以同时存在，
     * 此时商户看自己商户的数据，销售看自己负责的数据，管理员看全量。</p>
     */
    private static String applyOwnerFilter(String sql, String ownerColumn, Long roleId, String queryId) {
        if (RoleConstants.SALES == (roleId == null ? -1L : roleId)) {
            Long userId = UserContext.getUserId();
            if (userId == null) {
                throw new BusinessException(ErrorCode.FORBIDDEN.getCode(),
                        "当前账号缺少用户标识，无法查询" + queryId + "数据");
            }
            return sql.replace(OWNER_FILTER_MARK,
                    "AND " + ownerColumn + " = " + userId + " ");
        }
        return sql.replace(OWNER_FILTER_MARK, " ");
    }

    /** 替换所有 :name 占位；参数值已在 coerce 阶段转为安全字面量。 */
    private static String render(String sql, Map<String, Object> args) {
        StringBuilder result = new StringBuilder(sql.length() + 64);
        int cursor = 0;
        while (true) {
            int index = sql.indexOf(':', cursor);
            if (index < 0) {
                result.append(sql, cursor, sql.length());
                return result.toString();
            }
            int end = index + 1;
            while (end < sql.length() && Character.isLetterOrDigit(sql.charAt(end))) {
                end++;
            }
            String name = sql.substring(index + 1, end);
            if (!args.containsKey(name)) {
                result.append(sql, cursor, end);
            } else {
                result.append(sql, cursor, index).append(toLiteral(args.get(name)));
            }
            cursor = end;
        }
    }

    /** 转为 SQL 字面量。数值与布尔直接内联，其余按单引号字符串处理。 */
    private static String toLiteral(Object value) {
        if (value instanceof Long || value instanceof Integer) {
            return value.toString();
        }
        if (value instanceof Boolean flag) {
            return flag ? "1" : "0";
        }
        return "'" + escape((String) value) + "'";
    }

    /** 转义单引号与反斜杠，配合参数限长与类型校验共同阻止注入。 */
    private static String escape(String text) {
        return text.replace("\\", "\\\\").replace("'", "''");
    }

    /** 按声明类型解析参数值。 */
    private static Object coerce(ParamSpec spec, Object value, String queryId) {
        String text = String.valueOf(value).trim();
        return switch (spec.type()) {
            case ENUM -> {
                String matched = spec.values().stream()
                        .filter(candidate -> candidate.equalsIgnoreCase(text))
                        .findFirst()
                        .orElseThrow(() -> badRequest("查询 " + queryId + " 的参数 " + spec.name()
                                + " 只允许：" + spec.values()));
                yield matched;
            }
            case INT -> {
                long parsed = parseLong(spec, text, queryId);
                if (spec.max() != null && parsed > spec.max()) {
                    throw badRequest("查询 " + queryId + " 的参数 " + spec.name()
                            + " 不能超过 " + spec.max());
                }
                if (parsed < 0) {
                    throw badRequest("查询 " + queryId + " 的参数 " + spec.name() + " 不能为负数");
                }
                yield parsed;
            }
            case LONG -> {
                long parsed = parseLong(spec, text, queryId);
                if (parsed < 0) {
                    throw badRequest("查询 " + queryId + " 的参数 " + spec.name() + " 不能为负数");
                }
                yield parsed;
            }
            case BOOLEAN -> Boolean.parseBoolean(text);
            case DATE -> {
                try {
                    yield LocalDate.parse(text).toString();
                } catch (DateTimeParseException exception) {
                    throw badRequest("查询 " + queryId + " 的参数 " + spec.name()
                            + " 需要日期格式 yyyy-MM-dd");
                }
            }
            case STRING -> {
                int limit = spec.maxLength() == null ? 64 : spec.maxLength();
                if (text.length() > limit) {
                    throw badRequest("查询 " + queryId + " 的参数 " + spec.name()
                            + " 长度不能超过 " + limit);
                }
                // 枚举型字符串（如订单状态）必须命中声明值，否则 SQL 会静默返回空结果，
                // 模型会误判成「没有数据」而不是「参数写错了」。
                if (!text.isEmpty() && !spec.values().isEmpty()
                        && spec.values().stream().noneMatch(candidate -> candidate.equalsIgnoreCase(text))) {
                    throw badRequest("查询 " + queryId + " 的参数 " + spec.name()
                            + " 只允许：" + spec.values());
                }
                yield text;
            }
        };
    }

    private static long parseLong(ParamSpec spec, String text, String queryId) {
        try {
            return Long.parseLong(text);
        } catch (NumberFormatException exception) {
            throw badRequest("查询 " + queryId + " 的参数 " + spec.name() + " 需要整数");
        }
    }

    /** 生成给模型看的参数说明，用于参数错误时自我纠正。 */
    private static String describe(ParamSpec spec) {
        List<String> parts = new ArrayList<>();
        parts.add(spec.type().name().toLowerCase(Locale.ROOT));
        if (!spec.values().isEmpty()) {
            parts.add("可选：" + spec.values());
        }
        return String.join("，", parts);
    }

    private static BusinessException badRequest(String message) {
        return new BusinessException(ErrorCode.PARAM_ERROR.getCode(), message);
    }
}
