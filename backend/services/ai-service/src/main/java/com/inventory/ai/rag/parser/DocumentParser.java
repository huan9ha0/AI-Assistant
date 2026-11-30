package com.inventory.ai.rag.parser;

import java.nio.file.Path;
import java.util.List;

/**
 * 统一知识文档解析入口。
 *
 * <p>上层只需面对这一个接口：传入文件路径，即可拿到按标题/段落/表格切好的
 * 结构化内容（{@link ParsedDocument}）。具体走 Markdown 解析还是 Tika 解析，
 * 由实现类内部按文件类型路由。</p>
 */
public interface DocumentParser {
    /** 解析单个文件；解析失败时抛出 {@link DocumentParseException}。 */
    ParsedDocument parse(Path source);

    /**
     * 批量解析多个文件。
     * 与 {@link #parse(Path)} 不同，这里对每个文件单独捕获异常：
     * 单个文件失败不会中断后续文件，失败信息记录在结果的 failureReason 中。
     */
    List<DocumentParseResult> parseAll(Iterable<Path> sources);
}
