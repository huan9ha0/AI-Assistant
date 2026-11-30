package com.inventory.ai.rag.ingestion;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import com.inventory.ai.rag.KnowledgeSearchProperties;
import com.inventory.ai.rag.parser.DocumentParser;
import com.inventory.ai.rag.parser.ParsedDocument;
import com.inventory.ai.resilience.ExternalDependencyIsolationExecutor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 手动全量重建测试：扫描、清空、批量写入及稳定 ID。 */
@ExtendWith(MockitoExtension.class)
class KnowledgeIngestionServiceTest {
    @TempDir Path tempDir;
    @Mock DocumentParser documentParser;
    @Mock HierarchicalKnowledgeChunker chunker;
    @Mock VectorStore vectorStore;
    @Mock ElasticsearchClient elasticsearchClient;
    @Mock ExternalDependencyIsolationExecutor isolationExecutor;

    @Test
    void shouldPrepareBeforeClearingAndWriteStableDocuments() throws Exception {
        Files.writeString(tempDir.resolve("a.md"), "内容");
        KnowledgeIngestionProperties properties = properties();
        when(isolationExecutor.executeKnowledgeSearch(any(Supplier.class)))
                .thenAnswer(invocation -> ((Supplier<?>) invocation.getArgument(0)).get());
        ParsedDocument parsed = org.mockito.Mockito.mock(ParsedDocument.class);
        when(documentParser.parse(any(Path.class))).thenReturn(parsed);
        doAnswer(invocation -> {
            @SuppressWarnings("unchecked")
            Consumer<List<KnowledgeChunk>> consumer = invocation.getArgument(1);
            consumer.accept(List.of(KnowledgeChunk.builder().text("切片内容").section("说明")
                    .chunkIndex(0).chunkHash(Sha256Ids.sha256("切片内容")).build()));
            return 1;
        }).when(chunker).chunkInBatches(any(ParsedDocument.class), any());

        int count = service(properties).rebuildAll();

        ArgumentCaptor<List<Document>> documents = ArgumentCaptor.forClass(List.class);
        verify(elasticsearchClient).deleteByQuery(any(java.util.function.Function.class));
        verify(vectorStore).add(documents.capture());
        assertEquals(1, count);
        assertEquals("a.md", documents.getValue().get(0).getMetadata().get("source"));
        assertEquals(Sha256Ids.sha256("chunk:a.md:0:" + Sha256Ids.sha256("切片内容")),
                documents.getValue().get(0).getId());
    }

    @Test
    void shouldRejectEmptyKnowledgeDirectoryBeforeClearing() throws Exception {
        assertThrows(IllegalStateException.class, () -> service(properties()).rebuildAll());
        verify(elasticsearchClient, never()).deleteByQuery(any(java.util.function.Function.class));
    }

    private KnowledgeIngestionProperties properties() {
        KnowledgeIngestionProperties properties = new KnowledgeIngestionProperties();
        properties.setBaseDir(tempDir.toString());
        properties.setEmbeddingBatchSize(8);
        return properties;
    }

    private KnowledgeIngestionService service(KnowledgeIngestionProperties properties) {
        KnowledgeSearchProperties searchProperties = new KnowledgeSearchProperties();
        searchProperties.setIndexName("inventory-knowledge");
        return new KnowledgeIngestionService(documentParser, chunker, vectorStore, elasticsearchClient,
                properties, searchProperties, isolationExecutor);
    }
}
