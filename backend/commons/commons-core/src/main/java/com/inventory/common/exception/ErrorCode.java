package com.inventory.common.exception;

import lombok.Getter;

@Getter
public enum ErrorCode {

    SUCCESS(200, "操作成功"),

    PARAM_ERROR(400, "参数校验失败"),
    UNAUTHORIZED(401, "未登录或Token已过期"),
    FORBIDDEN(403, "无操作权限"),
    NOT_FOUND(404, "资源不存在"),
    BUSINESS_CONFLICT(409, "业务冲突"),
    TOO_MANY_REQUESTS(429, "请求过于频繁，请稍后重试"),
    INTERNAL_ERROR(500, "服务器内部错误"),
    SERVICE_UNAVAILABLE(503, "安全服务暂时不可用，请稍后重试"),
    DEPENDENCY_SERVICE_UNAVAILABLE(503, "依赖服务暂时不可用，请稍后重试"),

    USER_NOT_FOUND(2001, "用户不存在"),
    USERNAME_DUPLICATED(2002, "用户名已存在"),
    PASSWORD_ERROR(2003, "密码不正确"),
    ACCOUNT_DISABLED(2004, "账号已被停用"),
    LOGIN_LOCKED(2005, "登录失败次数过多，请15分钟后重试"),

    MERCHANT_NOT_FOUND(3001, "商户不存在"),

    TOKEN_EXPIRED(4010, "Token已过期，请重新登录"),
    TOKEN_INVALID(4011, "Token无效");

    private final Integer code;
    private final String message;

    ErrorCode(Integer code, String message) {
        this.code = code;
        this.message = message;
    }
}
