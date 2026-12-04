package com.inventory.ai.rag.ingestion;

import com.inventory.ai.rag.parser.ParsedBlock;
import com.inventory.ai.rag.parser.ParsedBlockType;
import com.inventory.ai.rag.parser.ParsedDocument;
import com.inventory.ai.resilience.ExternalDependencyIsolationExecutor;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

import java.text.BreakIterator;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * 递归下降式分层分块。
 *
 * <p>按文档结构从粗到细逐层下钻，任一层满足 token 上限即停止：</p>
 * <pre>
 *   章节(整节) → 子章节 → 段落(贪心合并) → 语义切分 → 句子切分 → token 硬切
 * </pre>
 *
 * <p>设计取舍：结构边界优先。章节与段落是文档作者给出的语义边界，比模型算出的
 * 句向量相似度更可靠且零成本；只有在单个段落仍然超限时，才降级到语义与句子切分。
 * 表格整块保留，超限时按行切分并重复表头。</p>
 */
@Component
@RequiredArgsConstructor
@EnableConfigurationProperties(KnowledgeIngestionProperties.class)
public class HierarchicalKnowledgeChunker {

    /** 分块触发的层级，写入 metadata 便于观测各层占比。 */
    public enum SplitLevel { SECTION, PARAGRAPH, SEMANTIC, SENTENCE, TOKEN }

    private final EmbeddingModel embeddingModel;
    private final KnowledgeIngestionProperties properties;
    private final ExternalDependencyIsolationExecutor isolationExecutor;

    /**
     * 解析块构建章节树后递归切分，按批次交给 consumer。
     *
     * @return 生成的块总数
     */
    public int chunkInBatches(ParsedDocument document, Consumer<List<KnowledgeChunk>> consumer) {
        SectionNode root = buildTree(document.getBlocks(), documentLabel(document));
        List<PendingChunk> produced = new ArrayList<>();
        emitSection(root, produced);
        String confidence = document.getStructureConfidence() == null
                ? "STRUCTURED" : document.getStructureConfidence().name();

        List<KnowledgeChunk> batch = new ArrayList<>(properties.getBatchSize());
        int index = 0;
        for (PendingChunk pending : produced) {
            if (pending.text().isBlank()) continue;
            checkLimit(index + 1);
            addBatch(batch, pending.toChunk(index++, confidence), consumer);
        }
        if (!batch.isEmpty()) consumer.accept(List.copyOf(batch));
        return index;
    }

    // ------------------------------------------------------------------ 结构树

    /** 章节节点：持有直属内容块与子节点，路径用于写入 section。 */
    private static final class SectionNode {
        private final String title;
        private final int level;
        private final List<String> path;
        private final List<ParsedBlock> blocks = new ArrayList<>();
        private final List<SectionNode> children = new ArrayList<>();

        private SectionNode(String title, int level, List<String> path) {
            this.title = title;
            this.level = level;
            this.path = path;
        }
    }

    /** 用标题栈把扁平块序列还原成章节树，正文块挂到当前章节下。 */
    private SectionNode buildTree(List<ParsedBlock> blocks, String documentLabel) {
        SectionNode root = new SectionNode(null, 0, List.of());
        Deque<SectionNode> stack = new ArrayDeque<>();
        stack.push(root);
        for (ParsedBlock block : blocks) {
            if (block.getType() == ParsedBlockType.PAGE_HEADER
                    || block.getType() == ParsedBlockType.PAGE_FOOTER) {
                continue;
            }
            if (block.getType() == ParsedBlockType.HEADING) {
                int level = block.getHeadingLevel() == null ? 1 : block.getHeadingLevel();
                while (stack.peek().level >= level) stack.pop();
                SectionNode node = new SectionNode(block.getText(), level, block.getHeadingPath());
                stack.peek().children.add(node);
                stack.push(node);
            } else {
                stack.peek().blocks.add(block);
            }
        }
        // 无任何标题（PDF/未用 Heading 样式的 Word）：用文件名作为 section，仍能标识来源
        if (root.children.isEmpty()) {
            SectionNode flat = new SectionNode(null, 0, List.of(documentLabel));
            flat.blocks.addAll(root.blocks);
            return flat;
        }
        // 单章节文档：直接以该章节为根，避免 section 退化成文件名
        if (root.blocks.isEmpty() && root.children.size() == 1) {
            return root.children.get(0);
        }
        return root;
    }

    // ------------------------------------------------------------------ 递归切分

    /**
     * 整节放得下就整节成块；否则先输出直属内容，再递归处理子章节。
     */
    private void emitSection(SectionNode node, List<PendingChunk> out) {
        if (nodeTokens(node) <= properties.getTokenLimit()) {
            String text = renderNode(node, false);
            if (!text.isBlank()) {
                out.add(new PendingChunk(text, sectionOf(node), null, SplitLevel.SECTION));
            }
            return;
        }
        emitBlocks(node.blocks, node, out);
        for (SectionNode child : node.children) {
            emitSection(child, out);
        }
    }

    /** 直属内容按段落贪心合并到 token 上限；单段超限则降级切分。 */
    private void emitBlocks(List<ParsedBlock> blocks, SectionNode node, List<PendingChunk> out) {
        StringBuilder buffer = new StringBuilder();
        for (ParsedBlock block : blocks) {
            String text = block.getText();
            int tokens = estimateTokens(text);
            if (tokens > properties.getTokenLimit()) {
                flushBuffer(buffer, node, out);
                splitOversized(block, node, out);
                continue;
            }
            if (estimateTokens(buffer.toString()) + tokens > properties.getTokenLimit()) {
                flushBuffer(buffer, node, out);
            }
            if (!buffer.isEmpty()) buffer.append('\n');
            buffer.append(text);
        }
        flushBuffer(buffer, node, out);
    }

    private void flushBuffer(StringBuilder buffer, SectionNode node, List<PendingChunk> out) {
        String text = buffer.toString().trim();
        buffer.setLength(0);
        if (!text.isBlank()) {
            out.add(new PendingChunk(text, sectionOf(node), null, SplitLevel.PARAGRAPH));
        }
    }

    /**
     * 单个块超过 token 上限时的降级路径：表格按行切，段落走语义 → 句子 → token。
     */
    private void splitOversized(ParsedBlock block, SectionNode node, List<PendingChunk> out) {
        if (block.getType() == ParsedBlockType.TABLE) {
            for (String part : splitTable(block.getText(), properties.getTokenLimit())) {
                out.add(new PendingChunk(part, sectionOf(node), block.getPageNumber(), SplitLevel.PARAGRAPH));
            }
            return;
        }
        for (String semanticPart : semanticSplit(block.getText())) {
            if (estimateTokens(semanticPart) <= properties.getTokenLimit()) {
                out.add(new PendingChunk(semanticPart, sectionOf(node), block.getPageNumber(), SplitLevel.SEMANTIC));
                continue;
            }
            for (String sentence : sentences(semanticPart)) {
                if (estimateTokens(sentence) <= properties.getTokenLimit()) {
                    out.add(new PendingChunk(sentence, sectionOf(node), block.getPageNumber(), SplitLevel.SENTENCE));
                    continue;
                }
                for (String tokenPart : tokenFallback(sentence)) {
                    out.add(new PendingChunk(tokenPart, sectionOf(node), block.getPageNumber(), SplitLevel.TOKEN));
                }
            }
        }
    }

    /** 表格按行切分，每片重复表头与分隔行，保证独立可读。 */
    private List<String> splitTable(String table, int budget) {
        String[] lines = table.split("\n");
        if (lines.length <= 2) return List.of(table);
        String header = lines[0] + "\n" + lines[1];
        List<String> parts = new ArrayList<>();
        StringBuilder buffer = new StringBuilder(header);
        for (int index = 2; index < lines.length; index++) {
            if (estimateTokens(buffer + "\n" + lines[index]) > budget && buffer.length() > header.length()) {
                parts.add(buffer.toString());
                buffer = new StringBuilder(header);
            }
            buffer.append('\n').append(lines[index]);
        }
        if (buffer.length() > header.length()) parts.add(buffer.toString());
        return parts;
    }

    // ------------------------------------------------------------------ 渲染与工具

    /** 递归渲染节点全文；withTitle 为 true 时把子章节标题作为结构标记插入。 */
    private String renderNode(SectionNode node, boolean withTitle) {
        StringBuilder text = new StringBuilder();
        if (withTitle && node.title != null) {
            text.append(node.title).append('\n');
        }
        for (ParsedBlock block : node.blocks) {
            if (!text.isEmpty()) text.append('\n');
            text.append(block.getText());
        }
        for (SectionNode child : node.children) {
            String rendered = renderNode(child, true);
            if (rendered.isBlank()) continue;
            if (!text.isEmpty()) text.append("\n\n");
            text.append(rendered);
        }
        return text.toString().trim();
    }

    /** 递归统计节点内容的 token 总量。 */
    private int nodeTokens(SectionNode node) {
        int total = 0;
        for (ParsedBlock block : node.blocks) {
            total += estimateTokens(block.getText());
        }
        for (SectionNode child : node.children) {
            total += nodeTokens(child);
        }
        return total;
    }

    /** 取文件名作为无结构文档的来源标识。 */
    private String documentLabel(ParsedDocument document) {
        if (document.getSource() == null) {
            return "未命名文档";
        }
        String name = document.getSource().getFileName().toString();
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    /** 章节路径文本；无标题时归入"文档说明"。 */
    private String sectionOf(SectionNode node) {
        if (node.path == null || node.path.isEmpty()) return "文档说明";
        return String.join(" > ", node.path.stream().filter(value -> !value.isBlank()).toList());
    }

    /** 估算 token：中文约 1 字 0.4 token，按字符数 / 2.5 近似。 */
    private static int estimateTokens(String text) {
        return text == null || text.isEmpty() ? 0 : Math.max(1, (int) Math.ceil(text.length() / 2.5));
    }

    /**
     * 语义切分：把长段落按句子切开，句子向量相似度低处作为断点。
     *
     * <p>仅在单个段落超限时调用，是结构切分之后的第二级降级。</p>
     */
    private List<String> semanticSplit(String text) {
        if (text.length() < properties.getSemanticMinCharacters()) return List.of(text);
        List<String> sentences = sentences(text);
        if (sentences.size() < 2) return List.of(text);
        List<float[]> embeddings = new ArrayList<>(sentences.size());
        int embeddingBatchSize = Math.max(1, properties.getEmbeddingBatchSize());
        for (int start = 0; start < sentences.size(); start += embeddingBatchSize) {
            int end = Math.min(sentences.size(), start + embeddingBatchSize);
            List<String> batch = sentences.subList(start, end);
            embeddings.addAll(isolationExecutor.executeAiProvider(() -> embeddingModel.embed(batch)));
        }
        List<String> result = new ArrayList<>();
        StringBuilder current = new StringBuilder(sentences.get(0));
        double previous = 1.0;
        for (int i = 1; i < sentences.size(); i++) {
            double similarity = cosine(embeddings.get(i - 1), embeddings.get(i));
            boolean boundary = similarity < properties.getSemanticSimilarityThreshold()
                    || previous - similarity >= properties.getSemanticDropThreshold();
            if (boundary && current.length() >= properties.getMinChunkCharacters()) {
                result.add(current.toString().trim());
                current.setLength(0);
            }
            current.append(sentences.get(i));
            previous = similarity;
        }
        if (!current.isEmpty()) result.add(current.toString().trim());
        return mergeShort(result);
    }

    /** Token 兜底：句子仍超限时按 token 强制切分。 */
    private List<String> tokenFallback(String text) {
        if (estimateTokens(text) <= properties.getTokenLimit()) return List.of(text);
        TokenTextSplitter splitter = TokenTextSplitter.builder()
                .withChunkSize(properties.getTokenLimit())
                .withMinChunkSizeChars(properties.getMinChunkCharacters())
                .withMaxNumChunks(properties.getMaxChunksPerDocument())
                .withKeepSeparator(true).build();
        return splitter.apply(List.of(new Document(text))).stream().map(Document::getText).toList();
    }

    /** 用 BreakIterator 按中文语义边界切分句子。 */
    private List<String> sentences(String text) {
        BreakIterator iterator = BreakIterator.getSentenceInstance(Locale.CHINA);
        iterator.setText(text);
        List<String> result = new ArrayList<>();
        int start = iterator.first();
        for (int end = iterator.next(); end != BreakIterator.DONE; start = end, end = iterator.next()) {
            String sentence = text.substring(start, end).trim();
            if (!sentence.isBlank()) result.add(sentence);
        }
        return result;
    }

    /** 把切出来的短句并入前一块，避免产出过碎的分块。 */
    private List<String> mergeShort(List<String> source) {
        List<String> merged = new ArrayList<>();
        for (String value : source) {
            if (!merged.isEmpty() && value.length() < properties.getMinChunkCharacters()) {
                int last = merged.size() - 1;
                merged.set(last, merged.get(last) + value);
            } else merged.add(value);
        }
        return merged;
    }

    /** 把块加入批次，凑满 batchSize 即回调 consumer 并清空批次。 */
    private void addBatch(List<KnowledgeChunk> batch, KnowledgeChunk chunk,
                          Consumer<List<KnowledgeChunk>> consumer) {
        batch.add(chunk);
        if (batch.size() >= properties.getBatchSize()) {
            consumer.accept(List.copyOf(batch));
            batch.clear();
        }
    }

    /** 分块总数超过配置上限立即报错，防止单文档生成海量块。 */
    private void checkLimit(int count) {
        if (count > properties.getMaxChunksPerDocument()) {
            throw new IllegalStateException("文档切片数量超过配置上限");
        }
    }

    /** 计算两个向量的余弦相似度。 */
    private double cosine(float[] left, float[] right) {
        double dot = 0, leftNorm = 0, rightNorm = 0;
        for (int i = 0; i < Math.min(left.length, right.length); i++) {
            dot += left[i] * right[i];
            leftNorm += left[i] * left[i];
            rightNorm += right[i] * right[i];
        }
        return leftNorm == 0 || rightNorm == 0 ? 0 : dot / Math.sqrt(leftNorm * rightNorm);
    }

    /** 待落盘的分块候选，附带触发切分的层级。 */
    private record PendingChunk(String text, String section, Integer pageNumber, SplitLevel level) {
        KnowledgeChunk toChunk(int index, String confidence) {
            return KnowledgeChunk.builder().text(text).section(section).pageNumber(pageNumber)
                    .splitLevel(level.name()).structureConfidence(confidence)
                    .chunkIndex(index).chunkHash(Sha256Ids.sha256(text)).build();
        }
    }
}
