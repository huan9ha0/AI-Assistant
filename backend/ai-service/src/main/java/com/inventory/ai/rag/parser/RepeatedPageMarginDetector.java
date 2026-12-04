package com.inventory.ai.rag.parser;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 根据跨页顶部/底部重复频率标记候选页眉页脚。
 *
 * <p>页眉页脚（如网站标题、页码、版权行）不属于文档正文，混入后既污染语义分块，
 * 也会被重复检索命中。判断依据很简单：同一段文本在足够多的页的顶部或底部反复出现，
 * 就认为它是页眉/页脚。</p>
 */
final class RepeatedPageMarginDetector {
    /** 每页取顶部/底部各多少块参与统计。 */
    private static final int MARGIN_BLOCKS = 2;
    /** 出现频率达到多少比例的页才判定为重复（由配置注入）。 */
    private final double frequency;

    RepeatedPageMarginDetector(double frequency) { this.frequency = frequency; }

    /**
     * 对解析出的块做页眉/页脚标记。
     *
     * <p>按页码分桶，若页码信息不足（少于 3 页）则无法统计规律，原样返回。
     * 判定命中后只改块的 type（PAGE_HEADER/PAGE_FOOTER），文本等其他字段原样保留，
     * 后续分块阶段据此跳过。</p>
     */
    List<ParsedBlock> mark(List<ParsedBlock> source) {
        // 按页码分组，只统计带页码的块
        Map<Integer, List<ParsedBlock>> pages = new LinkedHashMap<>();
        source.stream().filter(block -> block.getPageNumber() != null)
                .forEach(block -> pages.computeIfAbsent(block.getPageNumber(), key -> new ArrayList<>()).add(block));
        // 页码不足 3 页，没有统计意义，直接返回
        if (pages.size() < 3) return source;
        // 取每页前 MARGIN_BLOCKS 块统计页眉候选，后 MARGIN_BLOCKS 块统计页脚候选
        Set<String> headers = frequent(pages.values().stream()
                .map(values -> values.subList(0, Math.min(MARGIN_BLOCKS, values.size()))).toList(), pages.size());
        Set<String> footers = frequent(pages.values().stream().map(values ->
                values.subList(Math.max(0, values.size() - MARGIN_BLOCKS), values.size())).toList(), pages.size());
        // 逐块判定，重建块并替换 type；其余字段复制原值
        List<ParsedBlock> marked = new ArrayList<>(source.size());
        for (ParsedBlock block : source) {
            String key = normalize(block.getText());
            ParsedBlockType type = headers.contains(key) ? ParsedBlockType.PAGE_HEADER
                    : footers.contains(key) ? ParsedBlockType.PAGE_FOOTER : block.getType();
            marked.add(ParsedBlock.builder().type(type).text(block.getText()).pageNumber(block.getPageNumber())
                    .headingLevel(block.getHeadingLevel()).headingPath(block.getHeadingPath()).build());
        }
        return marked;
    }

    /**
     * 统计一组页边块中，出现次数达到 pageCount * frequency 的文本集合。
     *
     * <p>同一页边可能有多块文本，因此对每页先去重（distinct）再计数，
     * 避免一页内重复出现同一块时被多算。</p>
     */
    private Set<String> frequent(List<List<ParsedBlock>> margins, int pageCount) {
        Map<String, Integer> counts = new HashMap<>();
        for (List<ParsedBlock> margin : margins) margin.stream().map(ParsedBlock::getText)
                .map(this::normalize).filter(value -> !value.isBlank()).distinct()
                .forEach(value -> counts.merge(value, 1, Integer::sum));
        return counts.entrySet().stream().filter(entry -> entry.getValue() >= Math.ceil(pageCount * frequency))
                .map(Map.Entry::getKey).collect(java.util.stream.Collectors.toSet());
    }

    /**
     * 归一化用于比对的关键字：统一小写、折叠空白，并把形如
     * "第 3 页"、"12/ 34" 的页码统一成占位符 #page-number#。
     *
     * <p>这样不同页的页码即使数字不同，也被视为同一类页脚内容。</p>
     */
    private String normalize(String value) {
        String normalized = value.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
        if (normalized.matches("(?:第\\s*)?\\d+\\s*(?:页|/\\s*\\d+)?")) {
            return "#page-number#";
        }
        return normalized;
    }
}
