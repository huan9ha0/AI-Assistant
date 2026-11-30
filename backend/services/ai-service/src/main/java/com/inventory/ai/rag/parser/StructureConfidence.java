package com.inventory.ai.rag.parser;

/**
 * 解析结果的结构置信度。
 *
 * <p>不按文件格式判断，而按「是否真的解析出标题层级」判断：Markdown 与使用
 * Heading 样式的 Word 属于 STRUCTURED；PDF 以及未使用 Heading 样式的 Word
 * 只能拿到扁平段落，属于 FLAT。分块器据此选择章节递归或段落合并策略。</p>
 */
public enum StructureConfidence {
    /** 具备真实标题层级，可按章节递归切分。 */
    STRUCTURED,
    /** 无标题层级，只能按段落与 token 上限切分。 */
    FLAT
}
