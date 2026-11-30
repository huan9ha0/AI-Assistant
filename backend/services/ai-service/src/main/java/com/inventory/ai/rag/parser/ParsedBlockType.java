package com.inventory.ai.rag.parser;

/**
 * 文档解析后的结构块类型。
 *
 * <p>HEADING/PARAGRAPH/TABLE 是文档正文的真实结构；PAGE_HEADER/PAGE_FOOTER
 * 由 {@link RepeatedPageMarginDetector} 根据跨页重复规律识别出来，
 * 分块阶段会跳过它们，避免把页眉页脚混进知识内容。</p>
 */
public enum ParsedBlockType {
    /** 标题块，携带 headingLevel 和 headingPath。 */
    HEADING,
    /** 普通段落块。 */
    PARAGRAPH,
    /** 表格块，文本按行列拼接。 */
    TABLE,
    /** 跨页重复的页眉内容。 */
    PAGE_HEADER,
    /** 跨页重复的页脚内容（页码等）。 */
    PAGE_FOOTER
}
