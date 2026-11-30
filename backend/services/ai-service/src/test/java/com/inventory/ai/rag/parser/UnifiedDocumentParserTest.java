package com.inventory.ai.rag.parser;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.util.unit.DataSize;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UnifiedDocumentParserTest {
    @TempDir Path tempDir;

    @Test
    void shouldExtractMarkdownContentWithTika() throws Exception {
        Path file = tempDir.resolve("knowledge.md");
        Files.writeString(file, "\uFEFF# 库存管理\r\n\r\n说明文本\r\n\r\n## 权限\r\n| 角色 | 权限 |\r\n|---|---|\r\n| 销售 | 查询 |\r\n");
        UnifiedDocumentParser parser = parser(defaultProperties());

        ParsedDocument document = parser.parse(file);

        assertTrue(document.getBlocks().stream()
                .anyMatch(block -> block.getText().contains("说明文本")));
    }

    @Test
    void shouldContinueBatchWhenOneDocumentFails() throws Exception {
        Path valid = tempDir.resolve("valid.txt");
        Files.writeString(valid, "可提取的库存知识");
        Path invalid = tempDir.resolve("invalid.exe");
        Files.write(invalid, new byte[]{0, 1, 2});
        DocumentParsingProperties properties = defaultProperties();
        UnifiedDocumentParser parser = parser(properties);

        List<DocumentParseResult> results = parser.parseAll(List.of(invalid, valid));

        assertFalse(results.get(0).isSuccess());
        assertTrue(results.get(1).isSuccess());
    }

    @Test
    void shouldRejectOversizedFileBeforeParsing() throws Exception {
        Path file = tempDir.resolve("large.txt");
        Files.writeString(file, "too large");
        DocumentParsingProperties properties = defaultProperties();
        properties.setMaxFileSize(DataSize.ofBytes(2));

        DocumentParseResult result = parser(properties).parseAll(List.of(file)).get(0);

        assertFalse(result.isSuccess());
        assertTrue(result.getFailureReason().contains("文件大小超过限制"));
    }

    private UnifiedDocumentParser parser(DocumentParsingProperties properties) {
        DocumentTextCleaner cleaner = new DocumentTextCleaner();
        return new UnifiedDocumentParser(properties, new TikaStructuredParser(cleaner), cleaner);
    }

    private DocumentParsingProperties defaultProperties() {
        DocumentParsingProperties properties = new DocumentParsingProperties();
        properties.setAllowedMediaTypes(Set.of("text/markdown", "text/plain", "application/pdf",
                "application/msword", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"));
        properties.setMaxFileSize(DataSize.ofMegabytes(1));
        properties.setMaxProcessingTime(Duration.ofSeconds(5));
        return properties;
    }
}
