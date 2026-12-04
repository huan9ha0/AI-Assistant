package com.inventory.ai.rag.parser;

import lombok.RequiredArgsConstructor;
import org.apache.tika.metadata.Metadata;
import org.apache.tika.metadata.TikaCoreProperties;
import org.apache.tika.parser.AutoDetectParser;
import org.apache.tika.parser.ParseContext;
import org.springframework.stereotype.Component;
import org.xml.sax.Attributes;
import org.xml.sax.helpers.DefaultHandler;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 通过 Tika XHTML 事件提取页面、标题、段落和表格结构。
 *
 * <p>Tika 把 PDF/Word/纯文本等内容统一解析成 XHTML 事件流（SAX）。
 * 这里监听这些事件，把 <h1~6> 当标题、<p> 当段落、<table> 当表格，
 * 并在遇到带 page 样式的 <div> 时累计页码，最终产出结构化块。</p>
 */
@Component
@RequiredArgsConstructor
class TikaStructuredParser {
    /** 复用基础清洗器，统一各块文本的字符规整。 */
    private final DocumentTextCleaner cleaner;

    /**
     * 解析单个文件并提取结构化块。
     *
     * <p>用 {@link AutoDetectParser} 驱动 SAX 事件，事件处理器内部负责累计文本、
     * 维护标题路径和页码。解析完成后检查是否真的提取到文本——对于 PDF，
     * 扫描件没有文本层时会给出针对性提示。</p>
     *
     * @throws DocumentParseException 无可用文本、超限或疑似乱码时抛出
     */
    ParsedDocument parse(Path source, String mediaType, DocumentParsingProperties limits) throws Exception {
        Metadata metadata = new Metadata();
        metadata.set(TikaCoreProperties.RESOURCE_NAME_KEY, source.getFileName().toString());
        // 必须显式声明类型：否则 AutoDetectParser 会把 Markdown 探测成 text/plain，
        // 走 TextParser 输出纯文本，标题层级与表格结构全部丢失。
        metadata.set(Metadata.CONTENT_TYPE, mediaType);
        StructuredContentHandler handler = new StructuredContentHandler(cleaner, limits);
        try (InputStream input = Files.newInputStream(source)) {
            new AutoDetectParser().parse(input, handler, metadata, new ParseContext());
        }
        // 对识别出页码的块做页眉/页脚标记，剔除重复的页边内容
        List<ParsedBlock> blocks = new RepeatedPageMarginDetector(limits.getRepeatedMarginFrequency())
                .mark(handler.blocks());
        boolean hasText = blocks.stream().anyMatch(block -> !block.getText().isBlank());
        if (!hasText) {
            String message = "application/pdf".equals(mediaType)
                    ? "PDF 无法提取文本，可能是扫描件；当前未启用 OCR"
                    : "文档没有可提取文本";
            throw new DocumentParseException(message);
        }
        Map<String, String> values = new LinkedHashMap<>();
        for (String name : metadata.names()) values.put(name, metadata.get(name));
        return ParsedDocument.builder().source(source).mediaType(mediaType)
                .metadata(values).blocks(blocks).build();
    }

    /**
     * Tika 的 SAX 事件处理器，把 XHTML 事件流整理成 ParsedBlock 列表。
     *
     * <p>状态机核心：{@code capture} 记录当前正在捕获的元素名（p/h1~6/table），
     * 只有当 capture 非空时才累积字符。表格内的 td/th 会拼上 " | " 分隔符，
     * tr 结束时换行，从而把表格还原成可读的行列文本。</p>
     */
    private static final class StructuredContentHandler extends DefaultHandler {
        private final DocumentTextCleaner cleaner;
        private final DocumentParsingProperties limits;
        private final List<ParsedBlock> blocks = new ArrayList<>();
        /** 标题栈，用于生成当前块的 headingPath。 */
        private final List<String> headings = new ArrayList<>();
        /** 当前捕获元素的文本缓冲。 */
        private final StringBuilder text = new StringBuilder();
        /** 当前正在捕获的元素名；null 表示不在任何捕获状态。 */
        private String capture;
        /** 表格嵌套深度，用于区分表格内外的文本。 */
        private int tableDepth;
        /** 当前页码，从带 page 样式的 div 中累计。 */
        private int page;
        /** 已累计字符数，用于触发 maxCharacters 上限检查。 */
        private int characters;

        private StructuredContentHandler(DocumentTextCleaner cleaner, DocumentParsingProperties limits) {
            this.cleaner = cleaner;
            this.limits = limits;
        }

        @Override public void startElement(String uri, String localName, String qName, Attributes attributes) {
            String name = localName.isBlank() ? qName : localName;
            String css = attributes.getValue("class");
            // Tika 用带 page 样式的 div 表示分页，遇到即页码 +1
            if ("div".equals(name) && css != null && css.toLowerCase().contains("page")) page++;
            if ("table".equals(name)) { tableDepth++; capture = "table"; }
            else if (tableDepth > 0 && ("td".equals(name) || "th".equals(name))) text.append(" | ");
            // li 作为段落捕获：Markdown 列表是知识文档的主要载体，不捕获会整段丢失
            else if (capture == null && ("p".equals(name) || "li".equals(name) || name.matches("h[1-6]"))) {
                capture = name;
            }
        }

        @Override public void characters(char[] ch, int start, int length) {
            if (capture == null) return;
            // 边累加边校验总字符数，超限立即终止，避免超长文档拖垮内存
            characters += length;
            if (characters > limits.getMaxCharacters()) throw new DocumentParseException("提取文本长度超过限制");
            text.append(ch, start, length);
        }

        @Override public void endElement(String uri, String localName, String qName) {
            String name = localName.isBlank() ? qName : localName;
            // 表格行结束换行；整个表格结束则落盘为 TABLE 块
            if ("tr".equals(name) && tableDepth > 0) text.append('\n');
            if ("table".equals(name)) { tableDepth--; if (tableDepth == 0) finish(ParsedBlockType.TABLE, null); }
            else if (tableDepth == 0 && name.equals(capture)) {
                Integer level = name.matches("h[1-6]") ? Integer.parseInt(name.substring(1)) : null;
                finish(level == null ? ParsedBlockType.PARAGRAPH : ParsedBlockType.HEADING, level);
            }
        }

        /**
         * 结束一个块的捕获：清洗文本、更新标题栈、按上限校验后入列。
         *
         * <p>标题块会维护 headings 栈（同层弹出、不足补空），保证后续正文块的
         * headingPath 指向当前所在的章节路径。</p>
         */
        private void finish(ParsedBlockType type, Integer level) {
            String value = cleaner.clean(text.toString());
            text.setLength(0); capture = null;
            if (value.isBlank()) return;
            if (blocks.size() >= limits.getMaxBlocks()) throw new DocumentParseException("解析块数量超过限制");
            if (level != null) {
                while (headings.size() >= level) headings.remove(headings.size() - 1);
                while (headings.size() < level - 1) headings.add("");
                headings.add(value);
            }
            blocks.add(ParsedBlock.builder().type(type).text(value).pageNumber(page == 0 ? null : page)
                    .headingLevel(level).headingPath(headings.stream().filter(v -> !v.isBlank()).toList()).build());
        }

        List<ParsedBlock> blocks() { return List.copyOf(blocks); }
    }
}
