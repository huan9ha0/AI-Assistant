package com.inventory.ai.rag.ingestion;

import lombok.Builder;
import lombok.Value;

/**
 * 尚未写入数据库和向量库的知识片段。
 *
 * <p>分块器输出的中间产物：在真正入库前先以不可变对象在内存中流转，
 * 等凑成一个批次（batch）后再统一写入数据库和向量库。</p>
 */
@Value
@Builder
public class KnowledgeChunk {
    /** 分块后的文本内容。 */
    String text;
    /** 所属章节路径，如 "第一章 > 第一节"；无标题时为 "文档说明"。 */
    String section;
    /** 所在页码，未知为 null。 */
    Integer pageNumber;
    /** 在文档内的分块序号（从 0 开始）。 */
    int chunkIndex;
    /** 文本的 SHA-256 摘要，用于去重和定位。 */
    String chunkHash;
    /** 触发本次切分的层级：SECTION/PARAGRAPH/SEMANTIC/SENTENCE/TOKEN。 */
    String splitLevel;
    /** 源文档的结构置信度：STRUCTURED / FLAT。 */
    String structureConfidence;
}
