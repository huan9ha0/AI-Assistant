package com.inventory.ai.rag.parser;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;

import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 知识文档解析的资源与格式边界配置。
 *
 * <p>对应 application.yml 中 {@code knowledge.parsing} 前缀的配置项，
 * 用来约束“允许解析什么、最多消耗多少资源”，防止恶意或异常文档拖垮服务。</p>
 */
@Data
@ConfigurationProperties(prefix = "knowledge.parsing")
public class DocumentParsingProperties {
    /** 允许解析的 MIME 类型白名单，不在名单内的文件直接拒绝。 */
    private Set<String> allowedMediaTypes = new LinkedHashSet<>();
    /** 单个文件大小上限，默认 20MB。 */
    private DataSize maxFileSize = DataSize.ofMegabytes(20);
    /** 单文件解析超时，默认 30 秒，超时强制取消任务。 */
    private Duration maxProcessingTime = Duration.ofSeconds(30);
    /** 单个文档最多解析出的块数，防止海量碎片块拖垮内存。 */
    private int maxBlocks = 10_000;
    /** 单文件累计提取字符数上限。 */
    private int maxCharacters = 5_000_000;
    /** 判定页眉页脚的跨页重复频率阈值（0~1），默认 60% 的页都出现才认为重复。 */
    private double repeatedMarginFrequency = 0.6;
}
