package com.inventory.ai.rag.parser;

import lombok.RequiredArgsConstructor;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Markdown 结构化解析器。
 *
 * <p>Tika 3.x 已移除 Markdown 解析能力（tika-parser-text-module 仅剩 BOMDetector），
 * AutoDetectParser 会把 .md 降级为 text/plain，导致标题层级与表格结构全部丢失。
 * 知识库以 Markdown 为主，因此这里直接按语法扫描，产出与 Tika 路径一致的 ParsedBlock：
 * 标题维护层级栈生成 headingPath，表格整块保留，列表按行合并为正文块。</p>
 */
@RequiredArgsConstructor
class MarkdownStructuredParser {

    private static final Pattern HEADING = Pattern.compile("^(#{1,6})\\s+(.*)$");
    private static final Pattern TABLE_ROW = Pattern.compile("^\\s*\\|.*\\|\\s*$");
    private static final Pattern LIST_ITEM = Pattern.compile("^\\s*(?:[-*+]|\\d+\\.)\\s+.*$");
    private static final Pattern FENCE = Pattern.compile("^\\s*(```|~~~).*$");
    private static final Pattern RULE = Pattern.compile("^\\s*(?:-{3,}|\\*{3,}|_{3,})\\s*$");

    private final DocumentTextCleaner cleaner;

    /**
     * 解析 Markdown 文件为结构化块序列。
     */
    ParsedDocument parse(Path source, String mediaType, DocumentParsingProperties limits) throws IOException {
        List<String> lines = Files.readAllLines(source, StandardCharsets.UTF_8);
        List<ParsedBlock> blocks = new ArrayList<>();
        List<String> headings = new ArrayList<>();
        StringBuilder buffer = new StringBuilder();
        ParsedBlockType bufferType = ParsedBlockType.PARAGRAPH;
        boolean inCode = false;
        int characters = 0;

        for (String raw : lines) {
            characters += raw.length() + 1;
            if (characters > limits.getMaxCharacters()) {
                throw new DocumentParseException("提取文本长度超过限制");
            }

            // 代码块整段保留为正文，不解析其中的 # 或 |
            if (FENCE.matcher(raw).matches()) {
                inCode = !inCode;
                continue;
            }
            if (inCode) {
                append(buffer, raw);
                bufferType = ParsedBlockType.PARAGRAPH;
                continue;
            }

            if (raw.isBlank()) {
                flush(blocks, buffer, bufferType, headings, limits);
                continue;
            }
            if (RULE.matcher(raw).matches()) {
                flush(blocks, buffer, bufferType, headings, limits);
                continue;
            }

            Matcher heading = HEADING.matcher(raw);
            if (heading.matches()) {
                flush(blocks, buffer, bufferType, headings, limits);
                int level = heading.group(1).length();
                String title = heading.group(2).trim();
                pushHeading(headings, level, title);
                blocks.add(ParsedBlock.builder()
                        .type(ParsedBlockType.HEADING)
                        .text(title)
                        .headingLevel(level)
                        .headingPath(List.copyOf(headings))
                        .build());
                continue;
            }

            // 表格：连续以 | 开头的行合成一个块
            if (TABLE_ROW.matcher(raw).matches()) {
                if (bufferType != ParsedBlockType.TABLE) {
                    flush(blocks, buffer, bufferType, headings, limits);
                    bufferType = ParsedBlockType.TABLE;
                }
                append(buffer, raw.trim());
                continue;
            }

            // 列表与正文：切换类型时先落盘，避免表格后紧跟列表被合并
            if (bufferType == ParsedBlockType.TABLE) {
                flush(blocks, buffer, bufferType, headings, limits);
            }
            bufferType = ParsedBlockType.PARAGRAPH;
            append(buffer, LIST_ITEM.matcher(raw).matches() ? raw.trim() : raw);
        }
        flush(blocks, buffer, bufferType, headings, limits);

        if (blocks.size() > limits.getMaxBlocks()) {
            throw new DocumentParseException("解析块数量超过限制");
        }
        boolean hasText = blocks.stream().anyMatch(block -> !block.getText().isBlank());
        if (!hasText) {
            throw new DocumentParseException("文档没有可提取文本");
        }
        return ParsedDocument.builder().source(source).mediaType(mediaType).blocks(blocks).build();
    }

    /** 追加一行；表格行之间换行，普通正文行以空格连接。 */
    private void append(StringBuilder buffer, String line) {
        if (!buffer.isEmpty()) {
            buffer.append(buffer.charAt(0) == '|' ? '\n' : ' ');
        }
        buffer.append(line);
    }

    /** 结束当前缓冲，清洗后作为块加入；空内容跳过。 */
    private void flush(List<ParsedBlock> blocks, StringBuilder buffer, ParsedBlockType type,
                       List<String> headings, DocumentParsingProperties limits) {
        String value = cleaner.clean(buffer.toString());
        buffer.setLength(0);
        if (value.isBlank()) {
            return;
        }
        if (blocks.size() >= limits.getMaxBlocks()) {
            throw new DocumentParseException("解析块数量超过限制");
        }
        blocks.add(ParsedBlock.builder()
                .type(type)
                .text(value)
                .headingPath(headings.stream().filter(v -> !v.isBlank()).toList())
                .build());
    }

    /** 维护标题栈：同级替换、跳级补空，保证 headingPath 反映文档层级。 */
    private void pushHeading(List<String> headings, int level, String title) {
        while (headings.size() >= level) {
            headings.remove(headings.size() - 1);
        }
        while (headings.size() < level - 1) {
            headings.add("");
        }
        headings.add(title);
    }
}
