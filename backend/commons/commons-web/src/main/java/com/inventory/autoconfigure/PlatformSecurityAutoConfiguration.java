package com.inventory.autoconfigure;

import com.inventory.config.TrustedIdentityHeaderInterceptor;
import com.inventory.config.TrustedIdentityWebMvcConfig;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;

/** 为业务服务装配网关可信身份拦截器。 */
@AutoConfiguration(after = PlatformServiceAutoConfiguration.class)
public class PlatformSecurityAutoConfiguration {

    @Bean
    public TrustedIdentityHeaderInterceptor trustedIdentityHeaderInterceptor(
            @Value("${internal.auth.token}") String internalToken) {
        return new TrustedIdentityHeaderInterceptor(internalToken);
    }

    @Bean
    public TrustedIdentityWebMvcConfig trustedIdentityWebMvcConfig(
            TrustedIdentityHeaderInterceptor interceptor) {
        return new TrustedIdentityWebMvcConfig(interceptor);
    }
}
