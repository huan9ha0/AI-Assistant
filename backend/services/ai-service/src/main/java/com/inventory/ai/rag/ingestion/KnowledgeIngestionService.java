package com.inventory.ai.rag.ingestion;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import com.inventory.ai.rag.KnowledgeSearchProperties;
import com.inventory.ai.rag.parser.DocumentParser;
import com.inventory.ai.rag.parser.ParsedDocument;
import com.inventory.ai.resilience.ExternalDependencyIsolationExecutor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 固定目录知识库的手动全量重建服务。
 *
 * <p>先完成所有文件的发现、解析和分块，再清空 Elasticsearch 索引内的文档，最后批量
 * 写入新切片。索引 mapping 由部署脚本维护，此处只删除文档，不删除索引。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
@EnableConfigurationProperties(KnowledgeIngestionProperties.class)
public class KnowledgeIngestionService {
    private final DocumentParser documentParser;
    private final HierarchicalKnowledgeChunker chunker;
    private final VectorStore vectorStore;
    @Qualifier("knowledgeElasticsearchClient")
    private final ElasticsearchClient elasticsearchClient;
    private final KnowledgeIngestionProperties properties;
    private final KnowledgeSearchProperties searchProperties;
    private final ExternalDependencyIsolationExecutor isolationExecutor;

    /** 扫描固定目录并全量重建知识索引。 */
    public int rebuildAll() {
        List<PreparedChunk> chunks = prepareChunks(discoverSources());
        if (chunks.isEmpty()) {
            throw new IllegalStateException("知识目录中没有可构建的文档切片");
        }
        clearIndexDocuments();
        writeChunks(chunks);
        log.info("知识库全量重建完成，chunkCount={}", chunks.size());
        return chunks.size();
    }

    /** 扫描配置目录内支持的知识文件，按相对路径排序以保证重建顺序稳定。 */
    private List<Path> discoverSources() {
        Path baseDir = Path.of(properties.getBaseDir()).toAbsolutePath().normalize();
        if (!Files.isDirectory(baseDir)) {
            throw new IllegalStateException("知识目录不存在：" + baseDir);
        }
        try (var paths = Files.walk(baseDir)) {
            return paths.filter(Files::isRegularFile)
                    .filter(this::supportedFile)
                    .sorted(Comparator.comparing(path -> baseDir.relativize(path).toString()))
                    .toList();
        } catch (IOException exception) {
            throw new IllegalStateException("扫描知识目录失败：" + baseDir, exception);
        }
    }

    /** 解析并分块；此阶段完成前不会清空现有索引。 */
    private List<PreparedChunk> prepareChunks(List<Path> sources) {
        Path baseDir = Path.of(properties.getBaseDir()).toAbsolutePath().normalize();
        List<PreparedChunk> result = new ArrayList<>();
        for (Path source : sources) {
            ParsedDocument parsed = documentParser.parse(source);
            String relativeSource = baseDir.relativize(source).toString().replace('\\', '/');
            chunker.chunkInBatches(parsed, batch -> batch.forEach(chunk ->
                    result.add(new PreparedChunk(relativeSource, chunk))));
        }
        return result;
    }

    /** 仅删除索引中的文档，保留既有 mapping 与分析器配置。 */
    private void clearIndexDocuments() {
        isolationExecutor.executeKnowledgeSearch(() -> {
            try {
                elasticsearchClient.deleteByQuery(request -> request
                        .index(searchProperties.getIndexName())
                        .query(query -> query.matchAll(matchAll -> matchAll))
                        .conflicts(co.elastic.clients.elasticsearch._types.Conflicts.Proceed)
                        .refresh(true));
                return null;
            } catch (IOException exception) {
                throw new IllegalStateException("清空知识索引文档失败", exception);
            }
        });
    }

    /** 按 Embedding 限制分批写入向量库。写入失败时保留部分新索引，允许管理员重新执行。 */
    private void writeChunks(List<PreparedChunk> chunks) {
        List<Document> documents = chunks.stream().map(this::toDocument).toList();
        int batchSize = Math.max(1, properties.getEmbeddingBatchSize());
        for (int start = 0; start < documents.size(); start += batchSize) {
            List<Document> batch = documents.subList(start, Math.min(start + batchSize, documents.size()));
            isolationExecutor.executeKnowledgeSearch(() -> {
                vectorStore.add(batch);
                return null;
            });
        }
    }

    /** 使用相对路径、切片序号和正文哈希生成稳定 ID。 */
    private Document toDocument(PreparedChunk prepared) {
        KnowledgeChunk chunk = prepared.chunk();
        String id = Sha256Ids.sha256("chunk:" + prepared.source() + ":"
                + chunk.getChunkIndex() + ":" + chunk.getChunkHash());
        Map<String, Object> metadata = Map.of(
                "source", prepared.source(),
                "section", chunk.getSection(),
                "chunkIndex", chunk.getChunkIndex(),
                "splitLevel", chunk.getSplitLevel() == null ? "PARAGRAPH" : chunk.getSplitLevel(),
                "structureConfidence", chunk.getStructureConfidence() == null
                        ? "STRUCTURED" : chunk.getStructureConfidence());
        return Document.builder().id(id).text(chunk.getText()).metadata(metadata).build();
    }

    /** 判断文件是否是当前解析器支持的知识文档格式。 */
    private boolean supportedFile(Path path) {
        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
        return name.endsWith(".md") || name.endsWith(".txt") || name.endsWith(".pdf")
                || name.endsWith(".doc") || name.endsWith(".docx");
    }

    private record PreparedChunk(String source, KnowledgeChunk chunk) { }
}
