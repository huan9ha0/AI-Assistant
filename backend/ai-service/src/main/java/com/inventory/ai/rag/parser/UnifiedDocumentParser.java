package com.inventory.ai.rag.parser;

import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.apache.tika.Tika;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * 统一格式检测、限制校验、解析路由和批量容错。
 *
 * <p>这是 {@link DocumentParser} 的默认实现，也是解析管道的门面：负责
 * 检查文件合法性和大小、用 Tika 识别 MIME 类型、统一交给 Tika 解析器，
 * 并处理超时、中断等异常。</p>
 */
@Slf4j
@Service
@EnableConfigurationProperties(DocumentParsingProperties.class)
public class UnifiedDocumentParser implements DocumentParser {
    private final DocumentParsingProperties properties;
    private final TikaStructuredParser tikaParser;
    /** Markdown 专用解析器：Tika 3.x 已不支持 Markdown 结构，必须自解析。 */
    private final MarkdownStructuredParser markdownParser;
    /** Tika 的类型探测器，用于识别文件的 MIME 类型。 */
    private final Tika tika = new Tika();
    /** 固定大小的解析线程池，防止并发的文档解析打满 CPU。 */
    private final ExecutorService executor = Executors.newFixedThreadPool(2, runnable -> {
        Thread thread = new Thread(runnable, "knowledge-document-parser");
        thread.setDaemon(true);
        return thread;
    });

    public UnifiedDocumentParser(DocumentParsingProperties properties, TikaStructuredParser tikaParser,
                                 DocumentTextCleaner cleaner) {
        this.properties = properties;
        this.tikaParser = tikaParser;
        this.markdownParser = new MarkdownStructuredParser(cleaner);
    }

    @Override
    public ParsedDocument parse(Path source) {
        validateSource(source);
        // 提交到线程池并等待结果，统一处理超时/中断/执行异常，避免阻塞调用线程
        Future<ParsedDocument> task = executor.submit(() -> parseInternal(source));
        try {
            return task.get(properties.getMaxProcessingTime().toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException exception) {
            task.cancel(true);
            throw new DocumentParseException("文档解析超过最大处理时间：" + properties.getMaxProcessingTime(), exception);
        } catch (InterruptedException exception) {
            task.cancel(true);
            Thread.currentThread().interrupt();
            throw new DocumentParseException("文档解析被中断", exception);
        } catch (ExecutionException exception) {
            // 抛出的如果是业务上的解析异常则原样上抛，否则包装成统一的解析异常
            Throwable cause = exception.getCause();
            if (cause instanceof DocumentParseException parseException) throw parseException;
            throw new DocumentParseException("文档解析失败：" + safeMessage(cause), cause);
        }
    }

    @Override
    public List<DocumentParseResult> parseAll(Iterable<Path> sources) {
        List<DocumentParseResult> results = new ArrayList<>();
        for (Path source : sources) {
            try {
                results.add(DocumentParseResult.builder().source(source).success(true)
                        .document(parse(source)).build());
            } catch (RuntimeException exception) {
                // 单个文件失败只记录原因，不中断整个批量任务
                log.warn("知识文档解析失败，source={}, reason={}", source, exception.getMessage());
                results.add(DocumentParseResult.builder().source(source).success(false)
                        .failureReason(exception.getMessage()).build());
            }
        }
        return List.copyOf(results);
    }

    /**
     * 内部解析流程：检测类型 → 白名单校验 → 统一交给 Tika 解析。
     *
     * @throws Exception 类型不允许、解析失败等情况
     */
    private ParsedDocument parseInternal(Path source) throws Exception {
        String mediaType = detect(source);
        if (!properties.getAllowedMediaTypes().contains(mediaType)) {
            throw new DocumentParseException("不允许的文件类型：" + mediaType);
        }
        // Markdown 走自研结构解析：标题层级、表格、列表都能被正确识别
        if ("text/markdown".equals(mediaType)) {
            return markdownParser.parse(source, mediaType, properties);
        }
        ParsedDocument parsed = tikaParser.parse(source, mediaType, properties);
        // 统一按「解析结果是否含标题」判定置信度，不针对格式写分支：
        // 规范 Word 输出 h1~h6 → STRUCTURED；PDF 与未用 Heading 样式的 Word → FLAT
        boolean hasHeading = parsed.getBlocks().stream()
                .anyMatch(block -> block.getType() == ParsedBlockType.HEADING);
        return ParsedDocument.builder()
                .source(parsed.getSource())
                .mediaType(parsed.getMediaType())
                .metadata(parsed.getMetadata())
                .blocks(parsed.getBlocks())
                .structureConfidence(hasHeading ? StructureConfidence.STRUCTURED : StructureConfidence.FLAT)
                .build();
    }

    /**
     * 识别文件 MIME 类型。
     *
     * <p>.md 后缀直接认定是 Markdown（比内容探测更快更准）；其他文件交给
     * Tika 结合文件名做内容探测。</p>
     */
    private String detect(Path source) throws Exception {
        if (source.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".md")) return "text/markdown";
        try (InputStream input = Files.newInputStream(source)) {
            return tika.detect(input, source.getFileName().toString());
        }
    }

    /** 解析前的静态校验：文件必须存在、是普通文件，且大小不超过上限。 */
    private void validateSource(Path source) {
        if (source == null || !Files.isRegularFile(source)) {
            throw new DocumentParseException("文档不存在或不是普通文件：" + source);
        }
        try {
            if (Files.size(source) > properties.getMaxFileSize().toBytes()) {
                throw new DocumentParseException("文件大小超过限制：" + properties.getMaxFileSize());
            }
        } catch (java.io.IOException exception) {
            throw new DocumentParseException("无法读取文档大小", exception);
        }
    }

    /** 取异常的安全消息，避免打印 null 或抛错。 */
    private String safeMessage(Throwable cause) {
        return cause == null || cause.getMessage() == null ? "未知解析错误" : cause.getMessage();
    }

    @PreDestroy
    void shutdown() { executor.shutdownNow(); }
}
