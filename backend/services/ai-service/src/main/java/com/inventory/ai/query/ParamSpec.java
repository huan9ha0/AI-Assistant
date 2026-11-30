package com.inventory.ai.query;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;
import java.util.Set;

/**
 * 预设查询的参数定义。
 *
 * <p>参数类型决定绑定方式：枚举与数值按白名单校验后直接内联，字符串按字面量转义，
 * 因此模型无法通过参数注入 SQL。</p>
 *
 * <p>{@code roles} 用于声明参数的角色可见性。未声明表示所有角色可用；
 * 声明后其他角色传入该参数会被明确拒绝，避免「传了被静默忽略」的歧义。
 * 典型场景：{@code merchantId} 只对销售与管理员有意义，
 * 商户身份由服务端用户上下文强制注入，不应作为参数出现。</p>
 */
public record ParamSpec(
        String name,
        ParamType type,
        List<String> values,
        boolean required,
        @JsonProperty("default") Object defaultValue,
        Integer max,
        Integer maxLength,
        Set<String> roles
) {

    /** 参数类型，决定可接受的取值域与绑定策略。 */
    public enum ParamType {
        ENUM, INT, LONG, STRING, DATE, BOOLEAN
    }

    public ParamSpec {
        values = values == null ? List.of() : List.copyOf(values);
        roles = roles == null ? Set.of() : Set.copyOf(roles);
    }

    /** 当前角色是否可以使用该参数；未声明 roles 表示所有角色可用。 */
    public boolean allows(Long roleId) {
        return roles.isEmpty() || roles.contains(RoleNames.of(roleId));
    }

    /** 参数缺省时使用的有效值；无默认值且非必填时返回类型零值。 */
    public Object effectiveValue() {
        if (defaultValue != null) {
            return defaultValue;
        }
        return switch (type) {
            case INT, LONG -> 0L;
            case BOOLEAN -> false;
            case STRING, ENUM, DATE -> "";
        };
    }
}
