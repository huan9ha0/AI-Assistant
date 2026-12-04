package com.inventory.ai.rag.parser;

import lombok.Builder;
import lombok.Value;

import java.nio.file.Path;

/**
 * 批量解析中的单文件结果。
 *
 * <p>用于 {@link DocumentParser#parseAll} 的返回，让调用方可以逐个文件判断
 * 成功还是失败，而不会被单个坏文件中断整个批量任务。</p>
 */
@Value
@Builder
public class DocumentParseResult {
    /** 本次处理的源文件路径。 */
    Path source;
    /** 是否解析成功。 */
    boolean success;
    /** 解析成功时的结构化文档；失败时为 null。 */
    ParsedDocument document;
    /** 解析失败时的原因描述；成功时为 null。 */
    String failureReason;
}
