package com.inventory.common;

/**
 * 当前登录用户上下文
 * 在请求处理周期中持有当前用户ID和角色ID，线程安全
 */
public class UserContext {

    private static final ThreadLocal<Long> USER_ID_HOLDER = new ThreadLocal<>();

    private static final ThreadLocal<Long> ROLE_ID_HOLDER = new ThreadLocal<>();

    private static final ThreadLocal<Long> MERCHANT_ID_HOLDER = new ThreadLocal<>();

    public static void setUserId(Long userId) {
        USER_ID_HOLDER.set(userId);
    }

    public static Long getUserId() {
        return USER_ID_HOLDER.get();
    }

    public static void setRoleId(Long roleId) {
        ROLE_ID_HOLDER.set(roleId);
    }

    public static Long getRoleId() {
        return ROLE_ID_HOLDER.get();
    }

    public static void setMerchantId(Long merchantId) {
        MERCHANT_ID_HOLDER.set(merchantId);
    }

    public static Long getMerchantId() {
        return MERCHANT_ID_HOLDER.get();
    }

    public static void clear() {
        USER_ID_HOLDER.remove();
        ROLE_ID_HOLDER.remove();
        MERCHANT_ID_HOLDER.remove();
    }
}
