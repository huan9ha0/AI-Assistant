package com.inventory.ai.rag.parser;

import lombok.Builder;
import lombok.Value;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * 单个文件的结构化解析结果。
 *
 * <p>它是解析管道产出的统一中间模型：无论源文件是 Markdown、PDF 还是 Word，
 * 都会被整理成一组带标题层级、页码的 {@link ParsedBlock}，供后续分块/入库消费。</p>
 */
@Value
@Builder
public class ParsedDocument {
    /** 源文件路径。 */
    Path source;
    /** 检测到的 MIME 类型（如 text/markdown、application/pdf）。 */
    String mediaType;
    /** 文件级元数据（Tika 提取的标题、作者等；Markdown 仅保留文件名）。 */
    @Builder.Default
    Map<String, String> metadata = Map.of();
    /** 按文档顺序排列的结构化内容块。 */
    @Builder.Default
    List<ParsedBlock> blocks = List.of();
    /** 结构置信度：是否解析出真实标题层级。 */
    @Builder.Default
    StructureConfidence structureConfidence = StructureConfidence.STRUCTURED;
}
