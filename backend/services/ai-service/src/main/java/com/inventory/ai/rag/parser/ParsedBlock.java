package com.inventory.ai.rag.parser;

import lombok.Builder;
import lombok.Value;

import java.util.List;

/**
 * 可逐块消费的文档内容单元。
 *
 * <p>对应文档里的一个标题、一个段落或一张表格。携带该块所属的章节路径和
 * 页码，让分块器既能按结构切分，也能在入库时保留“章节>小节”的定位信息。</p>
 */
@Value
@Builder
public class ParsedBlock {
    /** 块类型（标题/段落/表格/页眉/页脚）。 */
    ParsedBlockType type;
    /** 清洗后的块文本。 */
    String text;
    /** 所在页码（能识别的格式才带；未知为 null）。 */
    Integer pageNumber;
    /** 当 type 为 HEADING 时的标题层级（1~6）；否则为 null。 */
    Integer headingLevel;
    /** 从文档根到本块的标题路径，如 ["第一章", "第一节"]；无标题时为空列表。 */
    @Builder.Default
    List<String> headingPath = List.of();
}
