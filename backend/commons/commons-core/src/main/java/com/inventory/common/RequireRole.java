package com.inventory.common;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 角色权限注解
 * 标注在Controller方法上，指定允许访问该接口的角色ID列表
 * 未标注此注解的方法，所有已登录用户均可访问
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface RequireRole {

    /**
     * 允许访问的角色ID数组
     */
    long[] value();
}
