package com.inventory.common;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Value;

/**
 * 请求鉴权使用的不可变用户快照，不包含密码，不共享可变数据库实体。
 */
@Value
public class AuthenticationUserSnapshot {
    Long userId;
    Long roleId;
    Long merchantId;
    Integer isEnabled;
    Integer tokenVersion;

    @JsonCreator
    public AuthenticationUserSnapshot(@JsonProperty("userId") Long userId,
                                      @JsonProperty("roleId") Long roleId,
                                      @JsonProperty("merchantId") Long merchantId,
                                      @JsonProperty("isEnabled") Integer isEnabled,
                                      @JsonProperty("tokenVersion") Integer tokenVersion) {
        this.userId = userId;
        this.roleId = roleId;
        this.merchantId = merchantId;
        this.isEnabled = isEnabled;
        this.tokenVersion = tokenVersion;
    }
}
