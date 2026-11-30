package com.inventory.ai.admission;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * AI 对话准入配置。
 */
@Data
@Validated
@ConfigurationProperties(prefix = "ai.admission")
public class AiAdmissionProperties {

    /** 同一部署共享的 Redis key 作用域。 */
    @NotBlank
    @Pattern(regexp = "[a-zA-Z0-9_-]+")
    private String scope = "inventory";

    /** 可分配的总容量。 */
    @Min(1)
    private int capacity = 200;

    /** 单次统一 Agent 请求占用的容量。 */
    @Min(1)
    private int agentWeight = 3;

    /** 单次 Agent 权重必须能从总容量中申请。 */
    @AssertTrue(message = "AI Agent容量权重不能超过总容量")
    public boolean isWeightWithinCapacity() {
        return agentWeight <= capacity;
    }
}
