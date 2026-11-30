package com.inventory.ai.diagnostics;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** Langfuse连接配置；启用连接不等于启用正文采集，凭据仅来自外部环境。 */
@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "ai.langfuse")
public class LangfuseProperties {
    private boolean enabled;
    private String baseUrl = "http://localhost:3001";
    private String publicKey = "";
    private String secretKey = "";
    private String projectId = "inventory-ai";
}
