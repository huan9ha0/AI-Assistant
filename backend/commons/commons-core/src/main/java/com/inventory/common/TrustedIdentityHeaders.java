package com.inventory.common;

/** 网关与微服务之间使用的可信身份 Header 名称。 */
public final class TrustedIdentityHeaders {
    public static final String INTERNAL_TOKEN = "X-Internal-Token";
    public static final String USER_ID = "X-Authenticated-User-Id";
    public static final String ROLE_ID = "X-Authenticated-Role-Id";
    public static final String MERCHANT_ID = "X-Authenticated-Merchant-Id";

    private TrustedIdentityHeaders() {
    }
}
