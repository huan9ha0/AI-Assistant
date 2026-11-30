package com.inventory.ai.query;

import com.inventory.common.RoleConstants;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 角色 ID 与 YAML 中角色名的双向映射。
 *
 * <p>预设查询与参数在 YAML 里用角色名声明（可读性优先），运行时用角色 ID 判定；
 * 映射集中在这里，避免各处重复维护。</p>
 */
public final class RoleNames {

    private static final Map<Long, String> BY_ID = new LinkedHashMap<>();
    private static final Map<String, Long> BY_NAME = new LinkedHashMap<>();

    static {
        register("SYSTEM_ADMIN", RoleConstants.SYSTEM_ADMIN);
        register("PURCHASE_ADMIN", RoleConstants.PURCHASE_ADMIN);
        register("SALES", RoleConstants.SALES);
        register("MERCHANT_USER", RoleConstants.MERCHANT_USER);
    }

    private RoleNames() {
    }

    private static void register(String name, long id) {
        BY_ID.put(id, name);
        BY_NAME.put(name, id);
    }

    /** 角色 ID 转角色名；未知 ID 返回 null。 */
    public static String of(Long roleId) {
        return roleId == null ? null : BY_ID.get(roleId);
    }

    /** 角色名转角色 ID；未知角色名返回 null。 */
    public static Long idOf(String name) {
        return name == null ? null : BY_NAME.get(name);
    }

    /** 是否为已登记的角色名。 */
    public static boolean isKnown(String name) {
        return name != null && BY_NAME.containsKey(name);
    }
}
