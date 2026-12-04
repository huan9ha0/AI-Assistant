package com.inventory.ai.memory;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * AI 会话记忆配置。
 *
 * <p>对应 application.yml 中 {@code ai.memory} 前缀。窗口裁剪按 token 预算触发，
 * 而不是按消息条数：条数与上下文开销没有稳定关系，短消息会白白占用摘要额度，
 * 长消息则可能单条就超出预算。</p>
 */
@Data
@ConfigurationProperties(prefix = "ai.memory")
public class AiMemoryProperties {

    /** Redis 记忆 key 前缀。 */
    private String keyPrefix = "ai:memory";

    /** 上下文 token 预算，超出后触发一次压缩。 */
    private int maxTokens = 8000;

    /** 压缩后保留的最近 token 数，这段保持原文不压缩。 */
    private int keepRecentTokens = 2000;

    /**
     * 窗口消息条数硬上限。
     *
     * <p>token 预算是主判据，这里只防极端情况（如大量极短消息）导致单个 Redis key 膨胀。</p>
     */
    private int hardMaxMessages = 200;

    /** 会话记忆过期时间，写入或刷新时续期。 */
    private Duration ttl = Duration.ofDays(1);

    /** 摘要文本最大字符数，超出直接截断。 */
    private int summaryMaxCharacters = 800;
}
