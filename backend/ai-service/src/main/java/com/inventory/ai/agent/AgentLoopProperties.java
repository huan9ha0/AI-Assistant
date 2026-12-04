package com.inventory.ai.agent;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** 显式 Agent 循环的预算配置；使用可变类供 Spring Boot 配置绑定。 */
@Data
@Validated
@ConfigurationProperties(prefix = "ai.agent-loop")
public class AgentLoopProperties {

    /** 主 Agent 最大决策步数。 */
    @Min(1)
    @Max(30)
    private int mainMaxSteps = 30;

    /** 一次任务的模型决策总次数上限。 */
    @Min(2)
    @Max(40)
    private int maxTotalDecisions = 30;

    /** 一次请求实际尝试的工具总数，批量中的每项单独计数。 */
    @Min(1)
    @Max(60)
    private int maxToolCalls = 30;

    /** 单次决策最多提出的工具数量，亦为单请求并行上限。 */
    @Min(1)
    @Max(6)
    private int maxBatchCalls = 3;

    /** 并行查询从提交到汇总的单项期限，包含排队；底层仍使用各自网络超时。 */
    @Min(100)
    @Max(30000)
    private int parallelToolTimeoutMillis = 4500;

    /** 任务时间用于限制新增网络重试，不改变已有底层调用的网络超时。 */
    @Min(100)
    @Max(600000)
    private int taskTimeoutMillis = 60000;

    /** 注入循环的会话摘要和窗口最大字符数。 */
    @Min(200)
    private int maxConversationCharacters = 3000;

    /** 模型维护的工作记忆最大字符数。 */
    @Min(200)
    private int maxWorkingMemoryCharacters = 2000;

    /** 单条工具结果进入工作记忆的最大字符数。 */
    @Min(500)
    private int maxToolResultCharacters = 20000;

    /** 每轮决策可见的工具证据总字符数。 */
    @Min(1000)
    private int maxEvidenceCharacters = 240000;
}
