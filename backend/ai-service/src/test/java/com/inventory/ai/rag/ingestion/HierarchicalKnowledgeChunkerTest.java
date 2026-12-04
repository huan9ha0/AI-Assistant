package com.inventory.ai.rag.ingestion;

import com.inventory.ai.rag.parser.ParsedBlock;
import com.inventory.ai.rag.parser.ParsedBlockType;
import com.inventory.ai.rag.parser.ParsedDocument;
import com.inventory.ai.resilience.ExternalDependencyIsolationExecutor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.embedding.EmbeddingModel;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 语义切分调用 Embedding 时必须遵守模型批量上限。 */
@ExtendWith(MockitoExtension.class)
class HierarchicalKnowledgeChunkerTest {
    @Mock EmbeddingModel embeddingModel;
    @Mock ExternalDependencyIsolationExecutor isolationExecutor;

    @Test
    void shouldUseEmbeddingBatchSizeForSemanticSplit() {
        KnowledgeIngestionProperties properties = new KnowledgeIngestionProperties();
        properties.setSemanticMinCharacters(100);
        properties.setEmbeddingBatchSize(8);
        properties.setBatchSize(64);
        when(isolationExecutor.executeAiProvider(any(Supplier.class)))
                .thenAnswer(invocation -> ((Supplier<?>) invocation.getArgument(0)).get());
        when(embeddingModel.embed(any(List.class))).thenAnswer(invocation -> {
            List<?> input = invocation.getArgument(0);
            List<float[]> vectors = new ArrayList<>(input.size());
            for (int i = 0; i < input.size(); i++) vectors.add(new float[]{1.0f, 0.0f});
            return vectors;
        });

        // 构造单个超过 token 上限的段落：只有这种情况才会降级到语义切分并调用 Embedding
        String sentence = "这是一段用于验证知识切片批量限制的中文业务说明内容，需要保持足够长度并形成多个句子。";
        ParsedDocument document = ParsedDocument.builder().blocks(List.of(
                ParsedBlock.builder().type(ParsedBlockType.PARAGRAPH)
                        .text(sentence.repeat(80)).build())).build();

        new HierarchicalKnowledgeChunker(embeddingModel, properties, isolationExecutor)
                .chunkInBatches(document, ignored -> { });

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<String>> batches = ArgumentCaptor.forClass(List.class);
        verify(embeddingModel, org.mockito.Mockito.atLeast(2)).embed(batches.capture());
        assertTrue(batches.getAllValues().stream().allMatch(batch -> batch.size() <= 8));
    }
}
