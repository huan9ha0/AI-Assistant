package com.inventory.ai.rag;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 知识片段重排（qwen3-rerank，DashScope 百炼 MaaS 网关）参数。
 *
 * <p>对应 application.yml 中 {@code knowledge.rerank} 前缀的配置项。
 * 与 {@link KnowledgeSearchProperties}（多路改写/混合检索）分开，便于按需替换服务方。</p>
 */
@Data
@ConfigurationProperties(prefix = "knowledge.rerank")
public class KnowledgeRerankProperties {
    /** DashScope 百炼业务空间 MaaS 网关根地址，不含路径。 */
    private String baseUrl = "";
    /** 重排模型名。 */
    private String model = "qwen3-rerank";
    /** DashScope API Key，通常从环境变量 DASHSCOPE_API_KEY 注入。 */
    private String apiKey = "";
}
