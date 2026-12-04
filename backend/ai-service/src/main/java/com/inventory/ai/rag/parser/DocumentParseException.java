package com.inventory.ai.rag.parser;

/**
 * 文档解析异常。
 *
 * <p>在解析的各个边界处抛出（文件不存在、类型不允许、大小超限、超时、
 * 无可用文本、疑似乱码、块数/字符数超限等），message 中带有明确、可记录
 * 的失败原因，便于上层写入错误日志或回写数据库。</p>
 */
public class DocumentParseException extends RuntimeException {
    /** 仅带失败原因的构造器。 */
    public DocumentParseException(String message) { super(message); }
    /** 带失败原因和底层异常链的构造器。 */
    public DocumentParseException(String message, Throwable cause) { super(message, cause); }
}
