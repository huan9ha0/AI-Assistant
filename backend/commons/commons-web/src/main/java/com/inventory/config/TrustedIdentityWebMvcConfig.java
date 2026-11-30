package com.inventory.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** 业务服务统一的可信身份与跨域配置。 */
public class TrustedIdentityWebMvcConfig implements WebMvcConfigurer {
    private final TrustedIdentityHeaderInterceptor trustedIdentityHeaderInterceptor;

    @Value("${security.cors.allowed-origins:http://localhost:5173}")
    private String allowedOrigins;

    public TrustedIdentityWebMvcConfig(TrustedIdentityHeaderInterceptor trustedIdentityHeaderInterceptor) {
        this.trustedIdentityHeaderInterceptor = trustedIdentityHeaderInterceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(trustedIdentityHeaderInterceptor)
                .addPathPatterns("/api/**", "/internal/**");
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/**")
                .allowedOrigins(allowedOrigins.split(","))
                .allowedMethods("GET", "POST", "PUT", "DELETE", "OPTIONS")
                .allowedHeaders("Authorization", "Content-Type", "Idempotency-Key")
                .allowCredentials(false)
                .maxAge(3600);
    }
}
